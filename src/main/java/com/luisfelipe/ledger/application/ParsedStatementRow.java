package com.luisfelipe.ledger.application;

import java.math.BigDecimal;
import java.time.Instant;

public record ParsedStatementRow(
        String externalId, String endToEndId, String txid, BigDecimal amount, Instant occurredAt) {}
