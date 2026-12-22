package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public final class Account {

    public static final UUID SYSTEM_ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final int MAX_NAME_LENGTH = 120;

    private final UUID id;
    private final String name;
    private final AccountType type;
    private BigDecimal balance;
    private final Instant createdAt;

    public Account(UUID id, String name, AccountType type, BigDecimal balance, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = validateName(name);
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.balance =
                Objects.requireNonNull(balance, "balance must not be null").setScale(2);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        if (this.type == AccountType.CUSTOMER && this.balance.compareTo(BigDecimal.ZERO) < 0) {
            throw new DomainException("Customer account balance cannot be negative");
        }
    }

    public static Account createCustomer(String name, Instant now) {
        return new Account(UUID.randomUUID(), name, AccountType.CUSTOMER, BigDecimal.ZERO.setScale(2), now);
    }

    public void credit(Money money) {
        Objects.requireNonNull(money, "money must not be null");
        if (type != AccountType.CUSTOMER) {
            throw new DomainException("System account balance must not be updated");
        }
        this.balance = this.balance.add(money.amount());
    }

    public void debit(Money money) {
        Objects.requireNonNull(money, "money must not be null");
        if (type != AccountType.CUSTOMER) {
            throw new DomainException("System account balance must not be updated");
        }
        if (this.balance.compareTo(money.amount()) < 0) {
            throw new InsufficientBalanceException(id, this.balance, money.amount());
        }
        this.balance = this.balance.subtract(money.amount());
    }

    public boolean isCustomer() {
        return type == AccountType.CUSTOMER;
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public AccountType type() {
        return type;
    }

    public BigDecimal balance() {
        return balance;
    }

    public Instant createdAt() {
        return createdAt;
    }

    private static String validateName(String name) {
        if (name == null || name.isBlank()) {
            throw new DomainException("Account name must not be blank");
        }
        String trimmed = name.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new DomainException("Account name must have at most " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }
}
