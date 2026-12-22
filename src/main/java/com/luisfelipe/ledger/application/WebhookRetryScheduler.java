package com.luisfelipe.ledger.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledger.pix.retry-enabled", havingValue = "true", matchIfMissing = true)
public class WebhookRetryScheduler {

    private final WebhookEventProcessor processor;

    public WebhookRetryScheduler(WebhookEventProcessor processor) {
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${ledger.pix.retry-interval:5s}")
    public void pollPendingEvents() {
        processor.processPendingEvents();
    }
}
