package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;
import java.util.UUID;

public class InsufficientBalanceException extends DomainException {

    public InsufficientBalanceException(UUID accountId, BigDecimal currentBalance, BigDecimal requested) {
        super("Insufficient balance for account " + accountId + ": available=" + currentBalance + ", requested="
                + requested);
    }
}
