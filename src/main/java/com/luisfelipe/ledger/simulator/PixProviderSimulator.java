package com.luisfelipe.ledger.simulator;

import com.luisfelipe.ledger.application.HmacSignatureVerifier;
import com.luisfelipe.ledger.application.PixWebhookService;
import com.luisfelipe.ledger.domain.Money;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("demo")
public class PixProviderSimulator {

    private static final String CSV_HEADER = "external_id,end_to_end_id,txid,amount,occurred_at";

    private final PixWebhookService webhookService;
    private final HmacSignatureVerifier signatureVerifier;
    private final List<SimulatedEntry> statementEntries = new CopyOnWriteArrayList<>();

    public PixProviderSimulator(PixWebhookService webhookService, HmacSignatureVerifier signatureVerifier) {
        this.webhookService = webhookService;
        this.signatureVerifier = signatureVerifier;
    }

    public SimulatedPaymentResult simulatePayment(
            String txid,
            BigDecimal webhookAmount,
            BigDecimal statementAmount,
            boolean dropWebhook,
            int deliveryCount,
            boolean duplicateInStatement) {
        Money validWebhookAmount = Money.of(webhookAmount);
        Money validStatementAmount = Money.of(statementAmount != null ? statementAmount : webhookAmount);
        String endToEndId = "E2E-SIM-" + UUID.randomUUID();
        Instant occurredAt = Instant.now().truncatedTo(ChronoUnit.MICROS);

        SimulatedEntry entry =
                new SimulatedEntry(endToEndId, endToEndId, txid, validStatementAmount.amount(), occurredAt);
        statementEntries.add(entry);
        if (duplicateInStatement) {
            statementEntries.add(entry);
        }

        int deliveries = 0;
        if (!dropWebhook) {
            String payload = """
                    {"eventType":"PAYMENT_RECEIVED","endToEndId":"%s","txid":"%s","amount":%s,"occurredAt":"%s"}
                    """.formatted(
                    endToEndId, txid, validWebhookAmount.amount().toPlainString(), occurredAt).trim();
            byte[] rawBody = payload.getBytes(StandardCharsets.UTF_8);
            String signature = signatureVerifier.signHex(rawBody);
            int attempts = Math.max(1, deliveryCount);
            for (int i = 0; i < attempts; i++) {
                webhookService.receive(rawBody, signature);
                deliveries++;
            }
        }

        return new SimulatedPaymentResult(endToEndId, txid, validStatementAmount.amount(), deliveries, dropWebhook);
    }

    public SimulatedRefundResult simulateRefund(String endToEndId, BigDecimal amount, boolean dropWebhook) {
        Money validAmount = Money.of(amount);
        String refundId = "RFD-SIM-" + UUID.randomUUID();
        Instant occurredAt = Instant.now().truncatedTo(ChronoUnit.MICROS);

        statementEntries.add(new SimulatedEntry(refundId, endToEndId, "", validAmount.negated(), occurredAt));

        if (!dropWebhook) {
            String payload = """
                    {"eventType":"REFUND_RECEIVED","refundId":"%s","endToEndId":"%s","amount":%s,"occurredAt":"%s"}
                    """.formatted(
                    refundId, endToEndId, validAmount.amount().toPlainString(), occurredAt).trim();
            byte[] rawBody = payload.getBytes(StandardCharsets.UTF_8);
            String signature = signatureVerifier.signHex(rawBody);
            webhookService.receive(rawBody, signature);
        }

        return new SimulatedRefundResult(refundId, endToEndId, validAmount.amount(), dropWebhook);
    }

    public String exportStatementCsv() {
        StringBuilder sb = new StringBuilder(CSV_HEADER).append('\n');
        for (SimulatedEntry entry : statementEntries) {
            sb.append(entry.externalId())
                    .append(',')
                    .append(entry.endToEndId())
                    .append(',')
                    .append(entry.txid())
                    .append(',')
                    .append(entry.amount().toPlainString())
                    .append(',')
                    .append(entry.occurredAt())
                    .append('\n');
        }
        return sb.toString();
    }

    public void clear() {
        statementEntries.clear();
    }

    public record SimulatedPaymentResult(
            String endToEndId,
            String txid,
            BigDecimal statementAmount,
            int webhookDeliveries,
            boolean webhookDropped) {}

    public record SimulatedRefundResult(
            String refundId, String endToEndId, BigDecimal amount, boolean webhookDropped) {}

    private record SimulatedEntry(
            String externalId, String endToEndId, String txid, BigDecimal amount, Instant occurredAt) {}
}
