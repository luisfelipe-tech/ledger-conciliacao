package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "transactions")
public class TransactionJpaEntity implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 10, updatable = false)
    private TransactionType type;

    @Column(name = "reverses_id", updatable = false)
    private UUID reversesId;

    @Column(name = "external_id", length = 100, unique = true, updatable = false)
    private String externalId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TransactionJpaEntity() {}

    public TransactionJpaEntity(UUID id, TransactionType type, UUID reversesId, String externalId, Instant createdAt) {
        this.id = id;
        this.type = type;
        this.reversesId = reversesId;
        this.externalId = externalId;
        this.createdAt = createdAt;
    }

    public static TransactionJpaEntity fromDomain(LedgerTransaction transaction) {
        return new TransactionJpaEntity(
                transaction.id(),
                transaction.type(),
                transaction.reversesId(),
                transaction.externalId(),
                transaction.createdAt());
    }

    public LedgerTransaction toDomain(java.util.List<com.luisfelipe.ledger.domain.Entry> entries) {
        return new LedgerTransaction(id, type, reversesId, externalId, createdAt, entries);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return true;
    }
}
