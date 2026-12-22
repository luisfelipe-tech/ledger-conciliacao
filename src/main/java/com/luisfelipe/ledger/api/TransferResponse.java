package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.Entry;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(UUID id, UUID fromAccountId, UUID toAccountId, BigDecimal amount, Instant createdAt) {

    public static TransferResponse from(LedgerTransaction transaction) {
        Entry debit = transaction.entries().stream()
                .filter(e -> e.amount().signum() < 0)
                .findFirst()
                .orElseThrow();
        Entry credit = transaction.entries().stream()
                .filter(e -> e.amount().signum() > 0)
                .findFirst()
                .orElseThrow();
        return new TransferResponse(
                transaction.id(), debit.accountId(), credit.accountId(), credit.amount(), transaction.createdAt());
    }
}
