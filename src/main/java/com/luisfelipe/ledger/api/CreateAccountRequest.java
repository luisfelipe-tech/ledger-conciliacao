package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.Account;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(
        @NotBlank(message = "name must not be blank")
        @Size(max = Account.MAX_NAME_LENGTH, message = "name must have at most 120 characters")
        String name) {}
