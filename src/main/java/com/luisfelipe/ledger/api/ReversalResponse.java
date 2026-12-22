package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.Entry;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReversalResponse(
        UUID id, UUID reversesId, UUID debitedAccountId, UUID creditedAccountId, BigDecimal amount, Instant createdAt) {

    public static ReversalResponse from(LedgerTransaction transaction) {
        Entry debit = transaction.entries().stream()
                .filter(e -> e.amount().signum() < 0)
                .findFirst()
                .orElseThrow();
        Entry credit = transaction.entries().stream()
                .filter(e -> e.amount().signum() > 0)
                .findFirst()
                .orElseThrow();
        return new ReversalResponse(
                transaction.id(),
                transaction.reversesId(),
                debit.accountId(),
                credit.accountId(),
                credit.amount(),
                transaction.createdAt());
    }
}
