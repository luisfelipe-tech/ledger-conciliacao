package com.luisfelipe.ledger.domain;

import java.time.Instant;

public record WebhookEvent(
        Long id,
        WebhookEventType eventType,
        String providerEventId,
        String payload,
        WebhookEventStatus status,
        String lastError,
        Instant receivedAt,
        Instant processedAt) {}
