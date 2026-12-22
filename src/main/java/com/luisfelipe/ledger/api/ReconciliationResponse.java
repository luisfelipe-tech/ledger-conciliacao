package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.StatementImport;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationResponse(
        UUID id,
        String fileHash,
        Instant periodFrom,
        Instant periodTo,
        Instant createdAt,
        List<ReconciliationItemResponse> items) {

    public static ReconciliationResponse from(StatementImport statementImport) {
        return new ReconciliationResponse(
                statementImport.id(),
                statementImport.fileHash(),
                statementImport.periodFrom(),
                statementImport.periodTo(),
                statementImport.createdAt(),
                statementImport.lines().stream()
                        .map(ReconciliationItemResponse::from)
                        .toList());
    }
}
