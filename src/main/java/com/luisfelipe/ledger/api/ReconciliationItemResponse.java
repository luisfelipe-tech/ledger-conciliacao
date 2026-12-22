package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.ReconciliationStatus;
import com.luisfelipe.ledger.domain.ResolutionStatus;
import com.luisfelipe.ledger.domain.StatementLine;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ReconciliationItemResponse(
        UUID id,
        String externalId,
        String endToEndId,
        String txid,
        BigDecimal statementAmount,
        BigDecimal ledgerAmount,
        Instant occurredAt,
        ReconciliationStatus status,
        ResolutionStatus resolutionStatus,
        UUID resolvedTransactionId,
        String justification) {

    public static ReconciliationItemResponse from(StatementLine line) {
        return new ReconciliationItemResponse(
                line.id(),
                line.externalId(),
                line.endToEndId(),
                line.txid(),
                line.statementAmount(),
                line.ledgerAmount(),
                line.occurredAt(),
                line.status(),
                line.resolutionStatus(),
                line.resolvedTransactionId(),
                line.justification());
    }
}
