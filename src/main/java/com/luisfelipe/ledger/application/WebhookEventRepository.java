package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.WebhookEvent;
import com.luisfelipe.ledger.domain.WebhookEventType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface WebhookEventRepository {

    Optional<Long> recordIfAbsent(WebhookEventType eventType, String providerEventId, String payloadJson);

    Optional<WebhookEvent> findByIdForUpdateSkipLocked(long id);

    List<WebhookEvent> findPendingForUpdateSkipLocked(int limit);

    void markProcessed(long id, Instant processedAt);

    void markNeedsReview(long id, String reason);

    void markPending(long id, String reason);
}
