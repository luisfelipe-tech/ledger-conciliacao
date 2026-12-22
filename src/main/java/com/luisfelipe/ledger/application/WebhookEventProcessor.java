package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.DuplicateExternalIdException;
import com.luisfelipe.ledger.domain.InsufficientBalanceException;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.OriginalPaymentNotFoundException;
import com.luisfelipe.ledger.domain.PixCharge;
import com.luisfelipe.ledger.domain.RefundLimitExceededException;
import com.luisfelipe.ledger.domain.WebhookEvent;
import com.luisfelipe.ledger.domain.WebhookEventType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Service
public class WebhookEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(WebhookEventProcessor.class);
    private static final int BATCH_SIZE = 50;

    private final WebhookEventRepository webhookEventRepository;
    private final PixChargeRepository chargeRepository;
    private final LedgerTransactionRepository transactionRepository;
    private final DepositService depositService;
    private final RefundService refundService;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public WebhookEventProcessor(
            WebhookEventRepository webhookEventRepository,
            PixChargeRepository chargeRepository,
            LedgerTransactionRepository transactionRepository,
            DepositService depositService,
            RefundService refundService,
            TransactionTemplate transactionTemplate,
            ObjectMapper objectMapper) {
        this.webhookEventRepository = webhookEventRepository;
        this.chargeRepository = chargeRepository;
        this.transactionRepository = transactionRepository;
        this.depositService = depositService;
        this.refundService = refundService;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
    }

    public void processEventById(long eventId) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                Optional<WebhookEvent> locked = webhookEventRepository.findByIdForUpdateSkipLocked(eventId);
                locked.ifPresent(this::handleEvent);
            });
        } catch (DuplicateExternalIdException ex) {
            markProcessedInNewTransaction(eventId);
        }
    }

    public int processPendingEvents() {
        Integer processed = transactionTemplate.execute(status -> {
            List<WebhookEvent> locked = webhookEventRepository.findPendingForUpdateSkipLocked(BATCH_SIZE);
            int count = 0;
            for (WebhookEvent event : locked) {
                handleEvent(event);
                count++;
            }
            return count;
        });
        return processed != null ? processed : 0;
    }

    private void handleEvent(WebhookEvent event) {
        if (event.eventType() == WebhookEventType.PAYMENT_RECEIVED) {
            handlePaymentReceived(event);
            return;
        }
        if (event.eventType() == WebhookEventType.REFUND_RECEIVED) {
            handleRefundReceived(event);
            return;
        }
        webhookEventRepository.markPending(event.id(), "Event type not supported: " + event.eventType());
    }

    private void handlePaymentReceived(WebhookEvent event) {
        PixWebhookCommand command = objectMapper.readValue(event.payload(), PixWebhookCommand.class);
        if (transactionRepository.existsByExternalId(command.endToEndId())) {
            webhookEventRepository.markProcessed(event.id(), Instant.now().truncatedTo(ChronoUnit.MICROS));
            return;
        }
        Optional<PixCharge> chargeOpt = chargeRepository.findByTxid(command.txid());
        if (chargeOpt.isEmpty()) {
            log.warn("Webhook event {} references unknown txid {}", event.id(), command.txid());
            webhookEventRepository.markNeedsReview(event.id(), "Unknown txid: " + command.txid());
            return;
        }
        PixCharge charge = chargeOpt.get();
        Money amount = Money.of(command.amount());
        depositService.deposit(charge.accountId(), amount, command.endToEndId());
        webhookEventRepository.markProcessed(event.id(), Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private void handleRefundReceived(WebhookEvent event) {
        PixWebhookCommand command = objectMapper.readValue(event.payload(), PixWebhookCommand.class);
        if (transactionRepository.existsByExternalId(command.refundId())) {
            webhookEventRepository.markProcessed(event.id(), Instant.now().truncatedTo(ChronoUnit.MICROS));
            return;
        }
        try {
            refundService.refund(command.endToEndId(), Money.of(command.amount()), command.refundId());
            webhookEventRepository.markProcessed(event.id(), Instant.now().truncatedTo(ChronoUnit.MICROS));
        } catch (OriginalPaymentNotFoundException ex) {
            log.info("Deferring refund webhook event {} until original payment arrives", event.id());
            webhookEventRepository.markPending(event.id(), ex.getMessage());
        } catch (InsufficientBalanceException | RefundLimitExceededException ex) {
            log.warn("Marking refund webhook event {} as NEEDS_REVIEW: {}", event.id(), ex.getMessage());
            webhookEventRepository.markNeedsReview(event.id(), ex.getMessage());
        }
    }

    private void markProcessedInNewTransaction(long eventId) {
        transactionTemplate.executeWithoutResult(status ->
                webhookEventRepository.markProcessed(eventId, Instant.now().truncatedTo(ChronoUnit.MICROS)));
    }
}
