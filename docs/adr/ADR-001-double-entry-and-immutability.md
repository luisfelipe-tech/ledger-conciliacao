# ADR-001: Partidas dobradas e imutabilidade no banco de dados

## Contexto
Sistemas financeiros que atualizam saldos diretamente ou permitem `UPDATE`/`DELETE` no histórico perdem trilha de auditoria e ficam vulneráveis a bugs silenciosos de divergência entre saldo e extrato.

## Decisão
- Toda movimentação gera uma linha em `transactions` e ao menos dois lançamentos em `entries` cuja soma é obrigatoriamente zero.
- Valores monetários usam `BigDecimal` no Java e `NUMERIC(19,2)` no PostgreSQL; valores com mais de 2 casas decimais são recusados (nunca arredondados).
- As invariantes críticas são aplicadas no próprio PostgreSQL (`V1__ledger.sql`):
  - Triggers `BEFORE UPDATE OR DELETE` (`entries_immutable`, `transactions_immutable`) rejeitam qualquer alteração ou exclusão.
  - `CONSTRAINT TRIGGER entries_zero_sum DEFERRABLE INITIALLY DEFERRED` valida no `COMMIT` que `SUM(entries.amount) = 0` por transação.
  - `CHECK (type = 'SYSTEM' OR balance >= 0)` impede saldo negativo em contas de cliente.
  - Índice único parcial `one_reversal_per_transaction ON transactions (reverses_id) WHERE type = 'REVERSAL'` impede estorno duplo enquanto permite múltiplas devoluções parciais (`REFUND`).

## Consequências
- Correções nunca alteram o passado: ocorrem exclusivamente por novas transações (`REVERSAL`, `REFUND` ou `ADJUSTMENT`).
- `accounts.balance` é uma projeção consolidada atualizada na mesma transação que insere os `entries`, sempre verificável contra `SUM(entries.amount)`.
