# ADR-004: Webhooks Pix duráveis, conciliação por extrato e devoluções fora de ordem

## Contexto
Integrações Pix reais apresentam entregas duplicadas, eventos perdidos, devoluções que chegam antes do pagamento e divergências de valor entre aviso e extrato bancário.

## Decisão
- **Autenticação HMAC-SHA256** sobre os bytes brutos da requisição (`X-Pix-Signature`) comparada em tempo constante (`MessageDigest.isEqual`) antes de parsear o JSON.
- **Ingestão e processamento em transações independentes:** o evento é gravado em `webhook_events` (`ON CONFLICT (event_type, provider_event_id) DO NOTHING`) antes do `200 OK`; o processamento ocorre em bean separado (`WebhookEventProcessor`) com `FOR UPDATE SKIP LOCKED`, e uma rotina agendada retoma eventos `RECEIVED`/`PENDING` em caso de queda após o `200`.
- **Defesa em profundidade:** `transactions.external_id UNIQUE` garante no banco que o mesmo `endToEndId` ou `refundId` nunca seja lançado duas vezes, seja via webhook ou via conciliação (`MISSING_IN_LEDGER`).
- **Devoluções fora de ordem e parciais:** devolução sem pagamento original fica `PENDING` e é destravada quando o pagamento chega; devolução sem saldo ou acima do valor do pagamento vai para `NEEDS_REVIEW` sem negativar a conta.
- **Conciliação por CSV:** `statement_imports.file_hash` único impede reimportação (`409`); `MISSING_IN_LEDGER` passa pelos mesmos `DepositService`/`RefundService`; `MISSING_IN_STATEMENT` vai para `NEEDS_REVIEW` sem estorno automático; `AMOUNT_MISMATCH` é corrigido via `ADJUSTMENT` travando o item (`FOR UPDATE`) e a conta do cliente.

## Consequências
- Nenhuma falha isolada de entrega de webhook corrompe o saldo; pagamentos perdidos são recuperados exatamente uma vez pela conciliação.
