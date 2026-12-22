package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.util.Objects;

public final class Money {

    private final BigDecimal amount;

    private Money(BigDecimal amount) {
        this.amount = amount;
    }

    public static Money of(BigDecimal value) {
        if (value == null) {
            throw new InvalidAmountException("Amount must not be null");
        }
        if (value.scale() > 2) {
            throw new InvalidAmountException("Amount must have at most 2 decimal places");
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidAmountException("Amount must be positive");
        }
        return new Money(value.setScale(2));
    }

    public static Money of(String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidAmountException("Amount must not be blank");
        }
        try {
            return of(new BigDecimal(value));
        } catch (NumberFormatException ex) {
            throw new InvalidAmountException("Invalid monetary amount: " + value);
        }
    }

    public BigDecimal amount() {
        return amount;
    }

    public BigDecimal negated() {
        return amount.negate();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Money other)) {
            return false;
        }
        return amount.compareTo(other.amount) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(amount);
    }

    @Override
    public String toString() {
        return amount.toPlainString();
    }
}
