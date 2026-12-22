package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.WebhookEventType;
import java.math.BigDecimal;
import java.time.Instant;

public record PixWebhookCommand(
        WebhookEventType eventType,
        String endToEndId,
        String refundId,
        String txid,
        BigDecimal amount,
        Instant occurredAt) {

    public String providerEventId() {
        return eventType == WebhookEventType.REFUND_RECEIVED ? refundId : endToEndId;
    }
}
