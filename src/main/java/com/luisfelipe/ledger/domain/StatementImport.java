package com.luisfelipe.ledger.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StatementImport(
        UUID id, String fileHash, Instant periodFrom, Instant periodTo, Instant createdAt, List<StatementLine> lines) {

    public StatementImport {
        lines = lines != null ? List.copyOf(lines) : List.of();
    }
}
