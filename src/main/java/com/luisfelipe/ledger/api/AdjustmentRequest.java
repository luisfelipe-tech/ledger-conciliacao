package com.luisfelipe.ledger.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdjustmentRequest(
        @NotBlank(message = "justification must not be blank")
        @Size(max = 500, message = "justification must have at most 500 characters")
        String justification) {}
