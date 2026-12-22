package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record LedgerTransaction(
        UUID id, TransactionType type, UUID reversesId, String externalId, Instant createdAt, List<Entry> entries) {

    public LedgerTransaction {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(entries, "entries must not be null");
        entries = List.copyOf(entries);
        if (entries.size() < 2) {
            throw new DomainException("Transaction must have at least two entries");
        }
        BigDecimal sum = entries.stream().map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(BigDecimal.ZERO) != 0) {
            throw new DomainException("Transaction entries must sum to zero");
        }
    }

    public static LedgerTransaction deposit(UUID customerAccountId, Money money, String externalId, Instant now) {
        UUID txId = UUID.randomUUID();
        List<Entry> entries = List.of(
                Entry.debit(txId, Account.SYSTEM_ACCOUNT_ID, money), Entry.credit(txId, customerAccountId, money));
        return new LedgerTransaction(txId, TransactionType.DEPOSIT, null, externalId, now, entries);
    }

    public static LedgerTransaction transfer(UUID fromAccountId, UUID toAccountId, Money money, Instant now) {
        Objects.requireNonNull(fromAccountId, "fromAccountId must not be null");
        Objects.requireNonNull(toAccountId, "toAccountId must not be null");
        if (fromAccountId.equals(toAccountId)) {
            throw new DomainException("Source and destination accounts must be different");
        }
        UUID txId = UUID.randomUUID();
        List<Entry> entries = List.of(Entry.debit(txId, fromAccountId, money), Entry.credit(txId, toAccountId, money));
        return new LedgerTransaction(txId, TransactionType.TRANSFER, null, null, now, entries);
    }
}
