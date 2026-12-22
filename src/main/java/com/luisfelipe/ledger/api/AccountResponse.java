package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(UUID id, String name, AccountType type, BigDecimal balance, Instant createdAt) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.id(), account.name(), account.type(), account.balance(), account.createdAt());
    }
}
