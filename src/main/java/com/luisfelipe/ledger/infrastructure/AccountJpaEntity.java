package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class AccountJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 10, updatable = false)
    private AccountType type;

    @Column(name = "balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AccountJpaEntity() {}

    public AccountJpaEntity(UUID id, String name, AccountType type, BigDecimal balance, Instant createdAt) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.balance = balance;
        this.createdAt = createdAt;
    }

    public static AccountJpaEntity fromDomain(Account account) {
        return new AccountJpaEntity(
                account.id(), account.name(), account.type(), account.balance(), account.createdAt());
    }

    public Account toDomain() {
        return new Account(id, name, type, balance, createdAt);
    }

    public void updateBalance(BigDecimal newBalance) {
        this.balance = newBalance;
    }

    public UUID getId() {
        return id;
    }
}
