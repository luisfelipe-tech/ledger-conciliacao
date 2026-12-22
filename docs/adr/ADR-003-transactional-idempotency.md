# ADR-003: Idempotência transacional no PostgreSQL

## Contexto
Clientes HTTP sofrem timeouts e reenviam requisições (`POST /transfers`, `POST /transfers/{id}/reversal`). Sem idempotência, retentativas duplicam movimentações financeiras.

## Decisão
- Exigir o cabeçalho `Idempotency-Key` em transferências e estornos.
- Executar todo o fluxo em uma única `@Transactional`:
  1. `SET LOCAL lock_timeout` (padrão `2s`).
  2. `INSERT INTO idempotency_keys (idem_key, request_hash) VALUES (?, ?) ON CONFLICT (idem_key) DO NOTHING`, onde `request_hash` é `SHA-256(endpoint + "\n" + corpoCanônico)`.
  3. Se inseriu: executa a operação, grava `response_status` e `response_body` (`JSONB`) e faz commit.
  4. Se já existia: devolve o mesmo status e corpo quando o hash é igual, ou `422 Unprocessable Content` quando o hash diverge.
- Estouro de `lock_timeout` (`SQLState 55P03`) tanto na chave quanto no lock de contas é traduzido para `409 Conflict`.

## Consequências
- Requisições simultâneas com a mesma chave são serializadas nativamente pelo lock de chave primária do PostgreSQL, sem depender de Redis ou lock distribuído externo.
- Falhas de regra de negócio (ex.: saldo insuficiente) fazem rollback da chave junto com a transação, permitindo nova tentativa com a mesma chave depois.
