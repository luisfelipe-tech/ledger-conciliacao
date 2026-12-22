package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PixCharge(String txid, UUID accountId, BigDecimal amount, Instant createdAt) {

    public PixCharge {
        if (txid == null || txid.isBlank()) {
            throw new DomainException("txid must not be blank");
        }
        Objects.requireNonNull(accountId, "accountId must not be null");
        Money validAmount = Money.of(amount);
        amount = validAmount.amount();
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static PixCharge create(UUID accountId, Money money, Instant now) {
        String txid = "PIX" + UUID.randomUUID().toString().replace("-", "");
        return new PixCharge(txid, accountId, money.amount(), now);
    }
}
