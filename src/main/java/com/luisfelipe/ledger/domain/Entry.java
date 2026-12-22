package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

public record Entry(Long id, UUID transactionId, UUID accountId, BigDecimal amount) {

    public Entry {
        Objects.requireNonNull(transactionId, "transactionId must not be null");
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        if (amount.scale() > 2) {
            throw new InvalidAmountException("Entry amount must have at most 2 decimal places");
        }
        if (amount.compareTo(BigDecimal.ZERO) == 0) {
            throw new InvalidAmountException("Entry amount must not be zero");
        }
        amount = amount.setScale(2);
    }

    public static Entry debit(UUID transactionId, UUID accountId, Money money) {
        return new Entry(null, transactionId, accountId, money.negated());
    }

    public static Entry credit(UUID transactionId, UUID accountId, Money money) {
        return new Entry(null, transactionId, accountId, money.amount());
    }
}
