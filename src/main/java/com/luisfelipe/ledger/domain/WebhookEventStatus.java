package com.luisfelipe.ledger.domain;

public enum WebhookEventStatus {
    RECEIVED,
    PENDING,
    PROCESSED,
    NEEDS_REVIEW,
    FAILED
}
