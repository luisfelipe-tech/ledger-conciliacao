package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.domain.Entry;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "entries")
public class EntryJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    protected EntryJpaEntity() {}

    public EntryJpaEntity(UUID transactionId, UUID accountId, BigDecimal amount) {
        this.transactionId = transactionId;
        this.accountId = accountId;
        this.amount = amount;
    }

    public static EntryJpaEntity fromDomain(Entry entry) {
        return new EntryJpaEntity(entry.transactionId(), entry.accountId(), entry.amount());
    }

    public Entry toDomain() {
        return new Entry(id, transactionId, accountId, amount);
    }
}
