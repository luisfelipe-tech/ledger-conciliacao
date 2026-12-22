# ADR-002: Trava pessimista ordenada e conta de sistema sem lock

## Contexto
Transferências concorrentes sobre a mesma conta sofrem *lost update* sob o nível padrão `READ COMMITTED` do PostgreSQL (comprovado na M3 com 50/50 transferências passando e divergência entre `balance` e `SUM(entries)`). Além disso, transferências simultâneas em direções opostas (`A -> B` e `B -> A`) podem causar *deadlock* se os locks forem adquiridos em ordens diferentes.

## Decisão
- Usar trava pessimista (`SELECT ... FOR UPDATE` via `@Lock(PESSIMISTIC_WRITE)`) nas contas de cliente em operações que alteram saldo.
- Em operações com duas contas (transferências e estornos), adquirir os locks **sempre em ordem determinística pelo `UUID` (`compareTo`)**, eliminando espera circular e deadlocks.
- **Nunca travar nem atualizar `accounts.balance` da conta de sistema (`external-world`)** em depósitos, devoluções ou ajustes; seu saldo real é derivável da soma dos `entries`.

## Alternativas descartadas
- **Trava otimista (`@Version`) com retry:** sob alta contenção na mesma conta, geraria cascata de `OptimisticLockException`, rollbacks e aumento de latência.
- **Atualizar `external-world.balance` a cada depósito:** transformaria a conta de sistema em um gargalo global serializando todos os depósitos do sistema na mesma linha.

## Consequências
- Eliminação de *lost updates* e deadlocks com código simples e previsível.
- Throughput de transferências escala com o número de contas distintas, limitado principalmente pelo pool de conexões do PostgreSQL.
