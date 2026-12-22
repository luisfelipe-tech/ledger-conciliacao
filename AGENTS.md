# Regras do projeto: Ledger com Conciliação

A especificação está em `docs/plano.md`. Leia antes de qualquer tarefa.
Se algo não estiver lá ou parecer errado, pergunte antes de decidir.

## Como trabalhar
- Uma etapa (M0 a M8) por vez. Não comece a próxima sem meu OK.
- Antes de codar, mostre um plano curto com os arquivos que vai criar ou alterar e espere aprovação.
- Depois de codar, rode `./mvnw verify` e mostre o resultado real.
- Explique as decisões de transação, trava e idempotência.
- Na M3, entregue primeiro a transferência sem trava e o teste falhando; só corrija após meu OK.
- Não faça commit nem push: sugira a mensagem e eu faço.

## Regras técnicas
- Java 21, Spring Boot 4.x, PostgreSQL, Flyway, Maven.
- Dinheiro é `BigDecimal` / `NUMERIC(19,2)`. Nunca `float` ou `double`.
- Lançamentos são imutáveis; correção só por estorno.
- `domain` não importa Spring nem JPA.
- O Pix é simulado. Webhooks são autenticados por HMAC e repetições não creditam de novo.
- Migration já commitada não é editada: crie uma nova.
- Não adicione dependências nem funcionalidades fora do plano sem perguntar.

## Qualidade
- Arquitetura limpa: `application` define interfaces (portas); `infrastructure` as implementa. Teste com ArchUnit protege `domain` e `application`.
- Nomes do negócio em inglês, métodos curtos, controllers sem regra de negócio.
- Spotless formata o código e é verificado no `./mvnw verify`.
- Valores com no máximo 2 casas (recusar, não arredondar), datas em UTC, sem corpo de requisição nos logs.
- Não trave nem atualize o saldo da conta de sistema.
- Desempenho só se afirma com medição (k6, depois da M4).

## Testes
- Testes de integração com PostgreSQL via Testcontainers, nunca H2.
- Nunca apague, desative ou enfraqueça um teste para ele passar.
- Testes de concorrência sem `@Transactional` na classe.
