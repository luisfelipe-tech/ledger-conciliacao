package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.TransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountEntryView(
        Long entryId, UUID transactionId, TransactionType transactionType, BigDecimal amount, Instant createdAt) {}
