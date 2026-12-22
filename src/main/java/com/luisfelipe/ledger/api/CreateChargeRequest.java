package com.luisfelipe.ledger.api;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateChargeRequest(
        @NotNull(message = "accountId must not be null") UUID accountId,
        @NotNull(message = "amount must not be null") BigDecimal amount) {}
