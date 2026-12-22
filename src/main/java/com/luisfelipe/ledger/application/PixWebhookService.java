package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.WebhookEventType;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class PixWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PixWebhookService.class);

    private final HmacSignatureVerifier signatureVerifier;
    private final WebhookEventRepository webhookEventRepository;
    private final WebhookEventProcessor webhookEventProcessor;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public PixWebhookService(
            HmacSignatureVerifier signatureVerifier,
            WebhookEventRepository webhookEventRepository,
            WebhookEventProcessor webhookEventProcessor,
            TransactionTemplate transactionTemplate,
            ObjectMapper objectMapper) {
        this.signatureVerifier = signatureVerifier;
        this.webhookEventRepository = webhookEventRepository;
        this.webhookEventProcessor = webhookEventProcessor;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
    }

    public void receive(byte[] rawBody, String signatureHeader) {
        signatureVerifier.verify(rawBody, signatureHeader);

        PixWebhookCommand command = parseAndValidate(rawBody);
        String payloadJson = new String(rawBody, StandardCharsets.UTF_8);

        // Transação 1: persiste o evento de forma durável antes de processar ou responder 200.
        Optional<Long> recordedId = transactionTemplate.execute(status ->
                webhookEventRepository.recordIfAbsent(command.eventType(), command.providerEventId(), payloadJson));

        if (recordedId == null || recordedId.isEmpty()) {
            return;
        }

        // Transação 2 (outro bean): processamento best-effort; se cair aqui, o scheduler retoma.
        try {
            webhookEventProcessor.processEventById(recordedId.get());
            if (command.eventType() == WebhookEventType.PAYMENT_RECEIVED) {
                webhookEventProcessor.processPendingEvents();
            }
        } catch (RuntimeException ex) {
            log.warn("Deferred processing of webhook event {} after durable ingestion", recordedId.get(), ex);
        }
    }

    private PixWebhookCommand parseAndValidate(byte[] rawBody) {
        PixWebhookCommand command;
        try {
            command = objectMapper.readValue(rawBody, PixWebhookCommand.class);
        } catch (JacksonException ex) {
            throw new DomainException("Malformed webhook payload");
        }
        if (command == null || command.eventType() == null) {
            throw new DomainException("eventType is required");
        }
        String providerEventId = command.providerEventId();
        if (providerEventId == null || providerEventId.isBlank() || providerEventId.length() > 100) {
            throw new DomainException("provider event identifier is required");
        }
        if (command.eventType() == WebhookEventType.PAYMENT_RECEIVED) {
            if (command.txid() == null
                    || command.txid().isBlank()
                    || command.txid().length() > 64) {
                throw new DomainException("txid is required for PAYMENT_RECEIVED");
            }
        }
        if (command.eventType() == WebhookEventType.REFUND_RECEIVED) {
            if (command.endToEndId() == null
                    || command.endToEndId().isBlank()
                    || command.endToEndId().length() > 100) {
                throw new DomainException("endToEndId is required for REFUND_RECEIVED");
            }
        }
        Money.of(command.amount());
        return command;
    }
}
