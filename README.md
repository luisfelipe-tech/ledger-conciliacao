# Ledger com Conciliação Pix

Ledger financeiro imutável de partidas dobradas em **Java 21**, **Spring Boot 4.2.1**, **PostgreSQL 18** e **Flyway**, construído para manter o saldo sempre correto mesmo diante de falhas típicas de integrações Pix: webhooks repetidos, perdidos, fora de ordem, devoluções parciais sem saldo ou divergências no extrato.

---

## O problema que este projeto resolve

Em integrações de pagamento (como Pix), confiar apenas no recebimento síncrono de webhooks gera bugs clássicos de dinheiro:
- **Concorrência (*lost update*):** duas transferências simultâneas leem o mesmo saldo e gastam além do disponível.
- **Retentativas HTTP:** o cliente sofre timeout e reenvia a transferência, duplicando o débito.
- **Falhas de webhook:** o provedor envia o mesmo aviso várias vezes, entrega uma devolução antes do pagamento original ou deixa de enviar um aviso de pagamento.
- **Divergência no extrato:** o valor liquidado pelo provedor difere do valor avisado.

Este projeto implementa um ledger onde **os lançamentos (`entries`) são a fonte da verdade imutável**, protegidos por constraints e triggers no PostgreSQL, travas pessimistas ordenadas, idempotência transacional, retomada de eventos com `FOR UPDATE SKIP LOCKED` e conciliação por extrato CSV.

---

## Arquitetura

Arquitetura limpa com dependências apontando para dentro, protegida automaticamente no build pelo **ArchUnit** (`ArchitectureTest`) e formatada pelo **Spotless** (`palantir-java-format`):

```text
com.luisfelipe.ledger
├── domain          # Account, Money, LedgerTransaction, Entry, modelos e exceções (zero Spring/JPA)
├── application     # Portas (interfaces) e casos de uso (Account, Deposit, Transfer, Reversal, Idempotency, Pix, Refund, Reconciliation)
├── api             # Controllers finos, DTOs (records), CorrelationIdFilter (MDC) e Problem Details (RFC 9457)
├── infrastructure  # Entidades JPA, repositórios Spring Data/JDBC e CsvStatementParser
└── simulator       # Simulador de provedor Pix ativo apenas no perfil "demo"
```

---

## Como rodar

### Subir aplicação + PostgreSQL 18 com um comando
```bash
docker compose up --build
```
- Aplicação: `http://localhost:8080`
- Health check: `GET http://localhost:8080/actuator/health`
- Para ativar o simulador de provedor Pix (`/demo/simulator/...`):
```bash
SPRING_PROFILES_ACTIVE=demo docker compose up --build
```

### Rodar build, formatação, ArchUnit e todos os testes (Testcontainers com `postgres:18-alpine`)
```bash
./mvnw verify
```

---

## Contrato da API

Especificação completa em [docs/openapi.yaml](docs/openapi.yaml). Todos os erros seguem **Problem Details (RFC 9457)** e todas as requisições propagam/geram `X-Correlation-Id`.

| Endpoint | Sucesso | Erros principais |
| --- | --- | --- |
| `POST /accounts` | `201` | `400` |
| `GET /accounts/{id}` | `200` | `404` |
| `GET /accounts/{id}/entries?page=0&size=20` | `200` | `400`, `404` |
| `POST /charges` | `201` | `400`, `404` |
| `POST /webhooks/pix` (`X-Pix-Signature`) | `200` | `400`, `401` |
| `POST /transfers` (`Idempotency-Key`) | `201` | `400`, `404`, `409`, `422` |
| `GET /transfers/{id}` | `200` | `404` |
| `POST /transfers/{id}/reversal` (`Idempotency-Key`) | `201` | `400`, `404`, `409`, `422` |
| `POST /reconciliations?from=...&to=...` (`text/csv` ou `multipart/form-data`) | `201` | `400`, `409` |
| `GET /reconciliations/{id}` | `200` | `404` |
| `POST /reconciliations/{id}/items/{itemId}/adjustment` | `201` | `400`, `404`, `409`, `422` |

---

## Evidência real de concorrência (M3: sem trava vs. com trava ordenada)

Cenário: conta origem com saldo inicial `100.00` recebendo **50 transferências simultâneas de `10.00`** (`TransferConcurrencyIntegrationTest`, PostgreSQL 18 real via Testcontainers):

| Implementação | Sucessos | Recusas (422) | `from.balance` | `SUM(entries)` origem | `to.balance` | `SUM(entries)` destino |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| **Sem trava (`findById`)** | 50 | 0 | `50.00` | `-400.00` | `60.00` | `500.00` |
| **Com `PESSIMISTIC_WRITE` ordenado por UUID** | 10 | 40 | `0.00` | `0.00` | `100.00` | `100.00` |

Sem trava, sob `READ COMMITTED`, múltiplas threads leram o mesmo snapshot positivo e sobrescreveram o saldo (*lost update*), passando pela constraint `no_negative_balance` enquanto a tabela imutável `entries` acumulava `-400.00`. Com trava pessimista ordenada por UUID, exatamente 10 transferências passam, 40 são recusadas e 40 transferências opostas simultâneas (`A -> B` e `B -> A`) executam com **zero deadlocks**.

---

## Resultado real do teste de carga (k6)

Executado com **Grafana k6** (`grafana/k6`) contra a aplicação e o PostgreSQL 18 rodando em Docker Compose (`docker compose up -d --build`), usando [k6/seed_1000_accounts.sql](k6/seed_1000_accounts.sql) e [k6/transfers.js](k6/transfers.js):

- **Máquina usada:** 12th Gen Intel(R) Core(TM) i5-1235U (12 CPUs lógicas), 7,4 GiB RAM, Linux `7.3.8-300.fc45.x86_64`, Docker Engine `29.10.2`, PostgreSQL `18-alpine`.
- **Cenário:** 1.000 contas de cliente com `R$ 10.000,00` cada (`R$ 10.000.000,00` totais), taxa constante de **200 transferências/s** por **30s**, com `Idempotency-Key` única por requisição.

| Métrica | Meta inicial | Resultado real medido |
| --- | --- | --- |
| Throughput efetivo | 200 req/s | **199,39 req/s** (5.983 transferências em 30s) |
| Latência p95 (`http_req_duration`) | `< 300 ms` | **24,92 ms** (mediana: `7,12 ms`, média: `14,23 ms`, p90: `15,95 ms`) |
| Erros 5xx | `0%` | **0,00%** (`0` de `5.983`, 100% `201 Created`) |
| Consistência final no PostgreSQL | `0` contas divergentes | **`0` divergências** nas 1.000 contas (`accounts.balance == SUM(entries.amount)`, total conservado em `10.000.000,00`) |

---

## Decisões de arquitetura (ADRs)

- [ADR-001: Partidas dobradas e imutabilidade no banco de dados](docs/adr/ADR-001-double-entry-and-immutability.md)
- [ADR-002: Trava pessimista ordenada e conta de sistema sem lock](docs/adr/ADR-002-pessimistic-locking-and-system-account.md)
- [ADR-003: Idempotência transacional no PostgreSQL](docs/adr/ADR-003-transactional-idempotency.md)
- [ADR-004: Webhooks Pix duráveis, conciliação por extrato e devoluções fora de ordem](docs/adr/ADR-004-pix-webhook-and-reconciliation.md)

---

## Limitações conhecidas

- **Sem autenticação/login de operadores:** conforme o escopo do projeto, não há controle de usuários; por isso, o endpoint de ajuste manual (`POST /reconciliations/{id}/items/{itemId}/adjustment`) registra a justificativa, mas **não identifica quem aprovou o ajuste**.
- **Provedor Pix simulado:** a integração Pix é simulada (ativa apenas no perfil `demo`), sem certificados mTLS nem API oficial do Banco Central/PSP.
- **Moeda única:** o ledger opera apenas em uma moeda (valores `NUMERIC(19,2)`).
- **Escala limitada pelo banco:** o pool de conexões do PostgreSQL é o gargalo principal sob contenção; habilitar virtual threads não remove esse limite.
- **Retenção de chaves de idempotência:** `idempotency_keys` não possui job de expurgo/TTL automático neste escopo.
