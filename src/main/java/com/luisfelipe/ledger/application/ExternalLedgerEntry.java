package com.luisfelipe.ledger.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ExternalLedgerEntry(
        UUID transactionId,
        String externalId,
        UUID customerAccountId,
        BigDecimal signedCustomerAmount,
        Instant createdAt) {}
