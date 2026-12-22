package com.luisfelipe.ledger.application;

public record IdempotencyRecord(String key, String requestHash, Integer responseStatus, String responseBody) {}
