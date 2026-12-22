# Ledger com Conciliação: plano do projeto

Luis Felipe Dantas da Costa · 22/12/2026

## Problema e escopo

Integrações Pix falham de formas conhecidas: o aviso chega duas vezes, não chega, chega fora de ordem ou não bate com o extrato. Este projeto mostra que **o saldo continua certo** mesmo assim: um ledger de partidas dobradas recebe os avisos de um provedor simulado e concilia o extrato dele.

**No escopo:** contas, cobranças, pagamentos e devoluções Pix por webhook, transferências, estornos, extrato, conciliação por CSV e um simulador de provedor.

**Fora do escopo:** front-end, login, microsserviços, mensageria e múltiplas moedas. O Pix é simulado e simplificado, sem a API oficial nem um provedor real, então não depende de usuários.

**Stack:** Java 21, Spring Boot 4.x (4.1 ou superior), PostgreSQL, Flyway, Maven, JUnit 6 e Testcontainers.

## Requisitos e regras

1. Toda transação gera lançamentos que somam zero. Crédito é positivo e débito é negativo.
2. Lançamentos nunca são alterados nem apagados. Correção se faz por estorno, devolução ou ajuste.
3. Conta de cliente nunca fica negativa. A conta de sistema (o “mundo externo”) pode ficar.
4. Depósitos nascem do webhook Pix e não se repetem (`endToEndId` único). Transferências e estornos exigem `Idempotency-Key`.
5. A fonte da verdade são os lançamentos. `accounts.balance` é um valor consolidado, atualizado na mesma transação que insere os lançamentos, e sempre igual à soma deles. A conta de sistema é exceção: não é travada nem tem o saldo atualizado, para não enfileirar todos os depósitos.
6. Dinheiro é `BigDecimal` no Java e `NUMERIC(19,2)` no banco.

## Banco de dados (Flyway V1)

Arquivo `src/main/resources/db/migration/V1__ledger.sql`:

```sql
CREATE TABLE accounts (
    id          UUID PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    type        VARCHAR(10)  NOT NULL CHECK (type IN ('CUSTOMER','SYSTEM')),
    balance     NUMERIC(19,2) NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT no_negative_balance CHECK (type = 'SYSTEM' OR balance >= 0)
);

CREATE TABLE transactions (
    id           UUID PRIMARY KEY,
    type         VARCHAR(10) NOT NULL
                 CHECK (type IN ('DEPOSIT','TRANSFER','REVERSAL','REFUND','ADJUSTMENT')),
    reverses_id  UUID REFERENCES transactions(id),
    external_id  VARCHAR(100) UNIQUE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE entries (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id  UUID NOT NULL REFERENCES transactions(id),
    account_id      UUID NOT NULL REFERENCES accounts(id),
    amount          NUMERIC(19,2) NOT NULL CHECK (amount <> 0)
);
CREATE INDEX idx_entries_account ON entries (account_id, id);
CREATE INDEX idx_entries_transaction ON entries (transaction_id);
CREATE UNIQUE INDEX one_reversal_per_transaction
    ON transactions (reverses_id) WHERE type = 'REVERSAL';

CREATE TABLE idempotency_keys (
    idem_key         VARCHAR(100) PRIMARY KEY,
    request_hash     CHAR(64) NOT NULL,
    response_status  INT,
    response_body    JSONB,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO accounts (id, name, type)
VALUES ('00000000-0000-0000-0000-000000000001', 'external-world', 'SYSTEM');

CREATE FUNCTION reject_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ledger is immutable';
END $$;

CREATE TRIGGER entries_immutable BEFORE UPDATE OR DELETE ON entries
    FOR EACH ROW EXECUTE FUNCTION reject_change();
CREATE TRIGGER transactions_immutable BEFORE UPDATE OR DELETE ON transactions
    FOR EACH ROW EXECUTE FUNCTION reject_change();

CREATE FUNCTION check_zero_sum() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT SUM(amount) FROM entries
        WHERE transaction_id = NEW.transaction_id) <> 0 THEN
        RAISE EXCEPTION 'unbalanced transaction %', NEW.transaction_id;
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER entries_zero_sum AFTER INSERT ON entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_zero_sum();
```

A V2 (Pix) cria `pix_charges` (`txid` e conta) e `webhook_events` (tipo, identificador no provedor, corpo e situação, com tipo e identificador únicos). A V3 (conciliação) cria `statement_imports` (hash do arquivo único) e `statement_lines`.

## Concorrência e idempotência

**Trava pessimista** (`@Lock(PESSIMISTIC_WRITE)`), porque muitas operações na mesma conta disputam a mesma linha e a trava otimista geraria muitas repetições. As contas de cliente são travadas **sempre na mesma ordem (pelo id)**, para evitar deadlock entre A→B e B→A.

Fluxo de uma transferência, tudo dentro de um único `@Transactional`:

1. `INSERT ... ON CONFLICT DO NOTHING` em `idempotency_keys`.
2. Se a chave já existe: hash igual devolve a resposta salva; hash diferente devolve 422.
3. Trava as duas contas em ordem e valida o saldo.
4. Insere a transação e os dois lançamentos e atualiza os saldos.
5. Grava a resposta na chave e faz o commit.

Uma segunda requisição simultânea com a mesma chave espera no passo 1 até a primeira terminar. Com `lock_timeout` configurado, uma espera longa vira 409. Se a regra de negócio falhar, o rollback remove a chave, e uma nova tentativa é avaliada de novo.

Virtual threads podem ser ligadas, mas não aumentam o limite do banco: o pool de conexões continua sendo o gargalo.

## Estrutura de pacotes

```text
com.luisfelipe.ledger
├── domain          # Account, Money, LedgerTransaction, Entry, exceções
├── application     # TransferService, DepositService, ReversalService,
│                   # ReconciliationService, IdempotencyService, PixWebhookService
├── api             # controllers, DTOs (records), tratamento de erros
└── infrastructure  # entidades JPA, repositories, leitor de CSV
```

O `domain` não importa nada do Spring nem do JPA.

## Qualidade e carga

**Arquitetura limpa:** as dependências apontam para dentro. `application` define interfaces (portas) para o que precisa do banco, e `infrastructure` as implementa. Um teste com ArchUnit quebra o build se `domain` ou `application` importarem `api` ou `infrastructure`.

**Código:** nomes do negócio em inglês, métodos curtos, controllers sem regra de negócio e formatação automática com Spotless, verificada no `./mvnw verify`.

**Dados:** valor positivo com no máximo 2 casas (recusar, nunca arredondar em silêncio), datas em UTC, validação na entrada, constraints no banco e logs sem corpo de requisição.

**Meta de carga inicial (calibrar após a primeira medição):** 200 transferências por segundo entre 1.000 contas, p95 abaixo de 300 ms, nenhum erro 5xx e saldos corretos ao final. Medir com k6 depois da M4 e publicar no README o resultado e a máquina usada.

**Regras complementares:** o hash de idempotência inclui o endpoint e o corpo; só transferências são estornadas (depósito se desfaz por devolução Pix) e um estorno não pode ser estornado; a conciliação recebe `from` e `to` com fuso.

## Integração Pix (simulada)

O webhook é autenticado por assinatura HMAC, gravado em `webhook_events` e só então respondido com 200. O simulador fica em um pacote à parte, ativo apenas no perfil `demo`.

| Falha simulada | Comportamento esperado |
| --- | --- |
| Aviso de pagamento repetido | Credita uma vez e responde 200 nas repetições |
| Aviso que nunca chega | A conciliação aponta `MISSING_IN_LEDGER` |
| Devolução antes do pagamento | Fica `PENDING` e é processada quando o pagamento chegar |
| Devolução parcial | Lança só a parte devolvida; a soma nunca passa do pagamento |
| Devolução sem saldo na conta | Fica `NEEDS_REVIEW`; o saldo não fica negativo |
| Valor diferente entre aviso e extrato | A conciliação aponta `AMOUNT_MISMATCH` |

## Resolução das divergências

| Divergência | Solução |
| --- | --- |
| `MISSING_IN_LEDGER` | Credita ou devolve pelo mesmo caminho do webhook; `external_id` único impede duplicar. Com `txid` desconhecido, vai para análise |
| `MISSING_IN_STATEMENT` | Vai para análise, sem estorno automático |
| `AMOUNT_MISMATCH` | `POST /reconciliations/{id}/items/{itemId}/adjustment` cria um lançamento `ADJUSTMENT` com justificativa; recusado se negativar a conta |
| `DUPLICATED` | A linha repetida é ignorada e fica registrada |

**Retomada de eventos:** uma rotina agendada reprocessa os `webhook_events` recebidos ou `PENDING`, usando `FOR UPDATE SKIP LOCKED`, para que uma queda depois do 200 não perca nada. Um teste derruba o processamento nesse ponto e confere o saldo.

**Operação:** segredo do HMAC em variável de ambiente, `health` pelo Actuator e um identificador de correlação nos logs. Como não há login, o ajuste não identifica quem aprovou; o README deve dizer isso.

## Contrato da API

| Endpoint | Sucesso | Erros |
| --- | --- | --- |
| `POST /accounts` | 201 | 400 |
| `GET /accounts/{id}` | 200 | 404 |
| `GET /accounts/{id}/entries` | 200 (paginado) | 404 |
| `POST /charges` | 201 | 400, 404 |
| `POST /webhooks/pix` | 200 | 400, 401 |
| `POST /transfers` | 201 | 400, 404, 409, 422 |
| `GET /transfers/{id}` | 200 | 404 |
| `POST /transfers/{id}/reversal` | 201 | 404, 409 (já estornada), 422 |
| `POST /reconciliations` (CSV) | 201 | 400, 409 (arquivo repetido) |
| `GET /reconciliations/{id}` | 200 | 404 |
| `POST /reconciliations/{id}/items/{itemId}/adjustment` | 201 | 400, 404, 409, 422 |

- **400:** requisição inválida ou sem `Idempotency-Key`.
- **401:** assinatura do webhook inválida.
- **409:** conflito de estado ou operação ainda em andamento.
- **422:** saldo insuficiente ou chave reutilizada com outro corpo.
- A repetição de uma requisição devolve o mesmo 201 e o mesmo corpo. Erros seguem Problem Details (RFC 9457).

**Resultados da conciliação:** `MATCHED`, `MISSING_IN_LEDGER`, `MISSING_IN_STATEMENT`, `AMOUNT_MISMATCH` e `DUPLICATED`.

**Chave da conciliação:** `transactions.external_id` guarda o `endToEndId` do pagamento ou o identificador da devolução. O CSV tem as colunas `external_id,end_to_end_id,txid,amount,occurred_at`, com devolução em valor negativo. Só pagamentos e devoluções do período entram na comparação, porque transferências internas não aparecem no extrato do provedor.

## Testes obrigatórios

Todos com PostgreSQL real via Testcontainers, e sem `@Transactional` na classe de teste (senão as outras threads não enxergam os dados).

| Cenário | Resultado esperado |
| --- | --- |
| Saldo 100,00 e 50 transferências simultâneas de 10,00 | 10 com sucesso, 40 recusadas, saldo 0,00 |
| Mesma requisição 5 vezes em paralelo, mesma chave | 1 transação e 2 lançamentos |
| Mesmo webhook 5 vezes em paralelo | 1 depósito |
| Queda depois do 200 do webhook | o evento é retomado e o saldo fica correto |
| Devolução antes do pagamento | processada depois, saldo correto |
| Devoluções parciais acima do pagamento | o excedente é recusado |
| Transferências A→B e B→A simultâneas | nenhum deadlock |
| `UPDATE` direto em `entries` | o banco rejeita |
| Transação desbalanceada | falha no commit |
| Extrato com erros plantados | cada divergência é encontrada |

Depois de cada teste de concorrência, verifique também que o saldo de cada conta de cliente é igual à soma dos lançamentos.

## Etapas e commits

| Etapa | Entrega | Commit sugerido |
| --- | --- | --- |
| M0 | Projeto, Docker Compose, CI no GitHub Actions | `chore: setup project and CI` |
| M1 | Migration V1 e testes das constraints | `feat: add immutable ledger schema` |
| M2 | Contas e depósito (caso de uso interno) | `feat: add accounts and deposits` |
| M3 | Transferências, travas e teste das 50 | `feat: add concurrent-safe transfers` |
| M4 | Idempotência e teste das repetições | `feat: enforce idempotency keys` |
| M5 | Cobranças, webhook Pix, repetição e retomada de pendentes | `feat: add pix webhook` |
| M6 | Conciliação, resolução das divergências e simulador | `feat: add statement reconciliation` |
| M7 | Devoluções parciais e fora de ordem | `feat: handle pix refunds` |
| M8 | Estorno, extrato, README, ADRs e OpenAPI | `docs: document architecture and decisions` |

Na M3, rode primeiro o teste das 50 transferências **sem trava**, registre o resultado errado no README e só então corrija.
