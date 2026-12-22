package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record StatementLine(
        UUID id,
        UUID importId,
        String externalId,
        String endToEndId,
        String txid,
        BigDecimal statementAmount,
        BigDecimal ledgerAmount,
        Instant occurredAt,
        ReconciliationStatus status,
        ResolutionStatus resolutionStatus,
        UUID resolvedTransactionId,
        String justification) {}
