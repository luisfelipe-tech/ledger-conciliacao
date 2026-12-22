package com.luisfelipe.ledger.domain;

public class IdempotencyKeyConflictException extends DomainException {

    public IdempotencyKeyConflictException(String key) {
        super("Idempotency-Key reused with a different request payload: " + key);
    }
}
