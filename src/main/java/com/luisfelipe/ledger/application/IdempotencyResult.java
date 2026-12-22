package com.luisfelipe.ledger.application;

public record IdempotencyResult(int status, String body, boolean replayed) {

    public static IdempotencyResult created(String body) {
        return new IdempotencyResult(201, body, false);
    }
}
