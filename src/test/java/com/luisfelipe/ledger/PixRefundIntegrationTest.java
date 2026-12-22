package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.PixWebhookController;
import com.luisfelipe.ledger.api.ReconciliationResponse;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.ChargeService;
import com.luisfelipe.ledger.application.DepositService;
import com.luisfelipe.ledger.application.HmacSignatureVerifier;
import com.luisfelipe.ledger.application.TransferService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.PixCharge;
import com.luisfelipe.ledger.domain.ReconciliationStatus;
import com.luisfelipe.ledger.domain.ResolutionStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "ledger.pix.retry-enabled=false")
class PixRefundIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    @Autowired
    private ChargeService chargeService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private HmacSignatureVerifier signatureVerifier;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void processesOutOfOrderRefundOnceOriginalPaymentArrives() {
        Account customer = accountService.create("Out Of Order Refund Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("100.00"));
        String endToEndId = "E2E-OOO-" + UUID.randomUUID();
        String refundId = "RFD-OOO-" + UUID.randomUUID();

        // 1. Devolução chega ANTES do pagamento -> 200 e fica PENDING
        ResponseEntity<Void> refundRes = postSignedWebhook(refundJson(refundId, endToEndId, "35.00"));
        assertThat(refundRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("0.00");
        assertThat(webhookStatus(refundId)).isEqualTo("PENDING");

        // 2. Pagamento chega depois -> credita 100.00 e destrava a devolução PENDING de 35.00 -> saldo final 65.00
        ResponseEntity<Void> payRes = postSignedWebhook(paymentJson(endToEndId, charge.txid(), "100.00"));
        assertThat(payRes.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(webhookStatus(endToEndId)).isEqualTo("PROCESSED");
        assertThat(webhookStatus(refundId)).isEqualTo("PROCESSED");

        BigDecimal balance = accountService.getById(customer.id()).balance();
        assertThat(balance).isEqualByComparingTo("65.00");
        assertThat(balance).isEqualByComparingTo(sumEntries(customer.id()));
    }

    @Test
    void allowsPartialRefundsUpToPaymentAmountAndRejectsExcess() {
        Account customer = accountService.create("Partial Refund Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("100.00"));
        String endToEndId = "E2E-PARTIAL-" + UUID.randomUUID();

        postSignedWebhook(paymentJson(endToEndId, charge.txid(), "100.00"));
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("100.00");

        String refund1 = "RFD-P1-" + UUID.randomUUID();
        String refund2 = "RFD-P2-" + UUID.randomUUID();
        String refund3Excess = "RFD-P3-" + UUID.randomUUID();

        postSignedWebhook(refundJson(refund1, endToEndId, "40.00"));
        postSignedWebhook(refundJson(refund2, endToEndId, "50.00"));
        // 40 + 50 + 20 = 110 > 100 -> excedente recusado (NEEDS_REVIEW)
        postSignedWebhook(refundJson(refund3Excess, endToEndId, "20.00"));

        assertThat(webhookStatus(refund1)).isEqualTo("PROCESSED");
        assertThat(webhookStatus(refund2)).isEqualTo("PROCESSED");
        assertThat(webhookStatus(refund3Excess)).isEqualTo("NEEDS_REVIEW");

        BigDecimal balance = accountService.getById(customer.id()).balance();
        assertThat(balance).isEqualByComparingTo("10.00");
        assertThat(balance).isEqualByComparingTo(sumEntries(customer.id()));

        // Repetição de refund já processado não debita de novo
        postSignedWebhook(refundJson(refund1, endToEndId, "40.00"));
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("10.00");
    }

    @Test
    void marksRefundWithoutSufficientBalanceAsNeedsReviewWithoutGoingNegative() {
        Account alice = accountService.create("No Balance Refund Alice");
        Account bob = accountService.create("No Balance Refund Bob");
        String endToEndId = "E2E-NOBAL-" + UUID.randomUUID();
        depositService.deposit(alice.id(), Money.of("100.00"), endToEndId);
        transferService.transfer(alice.id(), bob.id(), Money.of("80.00"));

        String refundId = "RFD-NOBAL-" + UUID.randomUUID();
        ResponseEntity<Void> res = postSignedWebhook(refundJson(refundId, endToEndId, "50.00"));
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(webhookStatus(refundId)).isEqualTo("NEEDS_REVIEW");
        BigDecimal balance = accountService.getById(alice.id()).balance();
        assertThat(balance).isEqualByComparingTo("20.00");
        assertThat(balance).isEqualByComparingTo(sumEntries(alice.id()));
    }

    @Test
    void autoResolvesMissingRefundViaReconciliationAndIgnoresLateWebhook() {
        Instant from = Instant.now().minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        Account customer = accountService.create("Recon Refund Customer");
        String endToEndId = "E2E-RECON-RFD-" + UUID.randomUUID();
        String refundId = "RFD-RECON-" + UUID.randomUUID();
        depositService.deposit(customer.id(), Money.of("100.00"), endToEndId);

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant to = now.plus(1, ChronoUnit.MINUTES);

        String csv = String.join(
                "\n",
                "external_id,end_to_end_id,txid,amount,occurred_at",
                endToEndId + "," + endToEndId + ",TX1,100.00," + now,
                refundId + "," + endToEndId + ",,-30.00," + now);

        ResponseEntity<ReconciliationResponse> recon = restClient
                .post()
                .uri("/reconciliations?from={from}&to={to}", from.toString(), to.toString())
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv)
                .retrieve()
                .toEntity(ReconciliationResponse.class);

        assertThat(recon.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(recon.getBody()).isNotNull();
        assertThat(recon.getBody().items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(refundId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.MISSING_IN_LEDGER);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.AUTO_RESOLVED);
            assertThat(item.resolvedTransactionId()).isNotNull();
        });

        BigDecimal balance = accountService.getById(customer.id()).balance();
        assertThat(balance).isEqualByComparingTo("70.00");
        assertThat(balance).isEqualByComparingTo(sumEntries(customer.id()));

        // Webhook atrasado da devolução já recuperada NÃO debita de novo
        postSignedWebhook(refundJson(refundId, endToEndId, "30.00"));
        assertThat(webhookStatus(refundId)).isEqualTo("PROCESSED");
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("70.00");
    }

    private ResponseEntity<Void> postSignedWebhook(String payload) {
        String signature = signatureVerifier.signHex(payload.getBytes(StandardCharsets.UTF_8));
        return restClient
                .post()
                .uri("/webhooks/pix")
                .header(PixWebhookController.SIGNATURE_HEADER, signature)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
    }

    private String paymentJson(String endToEndId, String txid, String amount) {
        return """
                {"eventType":"PAYMENT_RECEIVED","endToEndId":"%s","txid":"%s","amount":%s,"occurredAt":"2026-12-22T02:30:00Z"}
                """.formatted(endToEndId, txid, amount).trim();
    }

    private String refundJson(String refundId, String endToEndId, String amount) {
        return """
                {"eventType":"REFUND_RECEIVED","refundId":"%s","endToEndId":"%s","amount":%s,"occurredAt":"2026-12-22T02:30:00Z"}
                """.formatted(refundId, endToEndId, amount).trim();
    }

    private String webhookStatus(String providerEventId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM webhook_events WHERE provider_event_id = ?", String.class, providerEventId);
    }

    private BigDecimal sumEntries(UUID accountId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM entries WHERE account_id = ?", BigDecimal.class, accountId);
        return sum != null ? sum : BigDecimal.ZERO;
    }
}
