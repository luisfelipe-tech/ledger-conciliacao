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

    public static LedgerTransaction adjustment(UUID customerAccountId, BigDecimal signedAmount, Instant now) {
        Objects.requireNonNull(customerAccountId, "customerAccountId must not be null");
        Objects.requireNonNull(signedAmount, "signedAmount must not be null");
        if (signedAmount.scale() > 2) {
            throw new InvalidAmountException("Adjustment amount must have at most 2 decimal places");
        }
        if (signedAmount.compareTo(BigDecimal.ZERO) == 0) {
            throw new InvalidAmountException("Adjustment amount must not be zero");
        }
        BigDecimal normalized = signedAmount.setScale(2);
        UUID txId = UUID.randomUUID();
        List<Entry> entries = List.of(
                new Entry(null, txId, Account.SYSTEM_ACCOUNT_ID, normalized.negate()),
                new Entry(null, txId, customerAccountId, normalized));
        return new LedgerTransaction(txId, TransactionType.ADJUSTMENT, null, null, now, entries);
    }

    public static LedgerTransaction refund(
            UUID originalDepositTxId, UUID customerAccountId, Money money, String refundId, Instant now) {
        Objects.requireNonNull(originalDepositTxId, "originalDepositTxId must not be null");
        Objects.requireNonNull(customerAccountId, "customerAccountId must not be null");
        Objects.requireNonNull(money, "money must not be null");
        if (refundId == null || refundId.isBlank()) {
            throw new DomainException("refundId must not be blank");
        }
        UUID txId = UUID.randomUUID();
        List<Entry> entries = List.of(
                Entry.debit(txId, customerAccountId, money), Entry.credit(txId, Account.SYSTEM_ACCOUNT_ID, money));
        return new LedgerTransaction(txId, TransactionType.REFUND, originalDepositTxId, refundId, now, entries);
    }

    public static LedgerTransaction reversal(
            UUID originalTransferId, UUID originalFromId, UUID originalToId, Money money, Instant now) {
        Objects.requireNonNull(originalTransferId, "originalTransferId must not be null");
        Objects.requireNonNull(originalFromId, "originalFromId must not be null");
        Objects.requireNonNull(originalToId, "originalToId must not be null");
        Objects.requireNonNull(money, "money must not be null");
        UUID txId = UUID.randomUUID();
        List<Entry> entries =
                List.of(Entry.debit(txId, originalToId, money), Entry.credit(txId, originalFromId, money));
        return new LedgerTransaction(txId, TransactionType.REVERSAL, originalTransferId, null, now, entries);
    }
}
