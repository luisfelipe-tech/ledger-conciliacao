package com.luisfelipe.ledger.api;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateTransferRequest(
        @NotNull(message = "fromAccountId must not be null") UUID fromAccountId,
        @NotNull(message = "toAccountId must not be null") UUID toAccountId,
        @NotNull(message = "amount must not be null") BigDecimal amount) {}
