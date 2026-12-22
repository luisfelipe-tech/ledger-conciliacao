package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.PixCharge;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ChargeResponse(String txid, UUID accountId, BigDecimal amount, Instant createdAt) {

    public static ChargeResponse from(PixCharge charge) {
        return new ChargeResponse(charge.txid(), charge.accountId(), charge.amount(), charge.createdAt());
    }
}
