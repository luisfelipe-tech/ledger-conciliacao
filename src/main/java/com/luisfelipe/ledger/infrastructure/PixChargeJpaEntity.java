package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.domain.PixCharge;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "pix_charges")
public class PixChargeJpaEntity implements Persistable<String> {

    @Id
    @Column(name = "txid", nullable = false, length = 64, updatable = false)
    private String txid;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PixChargeJpaEntity() {}

    public PixChargeJpaEntity(String txid, UUID accountId, BigDecimal amount, Instant createdAt) {
        this.txid = txid;
        this.accountId = accountId;
        this.amount = amount;
        this.createdAt = createdAt;
    }

    public static PixChargeJpaEntity fromDomain(PixCharge charge) {
        return new PixChargeJpaEntity(charge.txid(), charge.accountId(), charge.amount(), charge.createdAt());
    }

    public PixCharge toDomain() {
        return new PixCharge(txid, accountId, amount, createdAt);
    }

    @Override
    public String getId() {
        return txid;
    }

    @Override
    public boolean isNew() {
        return true;
    }
}
