package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.luisfelipe.ledger.api.PixWebhookController;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.ChargeService;
import com.luisfelipe.ledger.application.HmacSignatureVerifier;
import com.luisfelipe.ledger.application.WebhookEventProcessor;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.PixCharge;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "ledger.pix.retry-enabled=false")
class PixWebhookIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    @Autowired
    private ChargeService chargeService;

    @Autowired
    private HmacSignatureVerifier signatureVerifier;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private WebhookEventProcessor webhookEventProcessor;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        reset(webhookEventProcessor);
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void rejectsMissingOrInvalidSignatureWithUnauthorized() {
        String endToEndId = "E2E-UNAUTH-" + UUID.randomUUID();
        String payload = paymentJson(endToEndId, "PIX-ANY", "50.00");

        ResponseEntity<ProblemDetail> missing = restClient
                .post()
                .uri("/webhooks/pix")
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<ProblemDetail> invalid = restClient
                .post()
                .uri("/webhooks/pix")
                .header(PixWebhookController.SIGNATURE_HEADER, "deadbeef")
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM webhook_events WHERE provider_event_id = ?", Integer.class, endToEndId);
        assertThat(count).isEqualTo(0);
    }

    @Test
    void rejectsMalformedOrInvalidPayloadWithBadRequest() {
        String payload = paymentJson("E2E-BAD-" + UUID.randomUUID(), "PIX-BAD", "10.005");
        String signature = signatureVerifier.signHex(payload.getBytes(StandardCharsets.UTF_8));

        ResponseEntity<ProblemDetail> response = restClient
                .post()
                .uri("/webhooks/pix")
                .header(PixWebhookController.SIGNATURE_HEADER, signature)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void processesValidPaymentWebhookAndCreditsAccount() {
        Account customer = accountService.create("Pix Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("200.00"));
        String endToEndId = "E2E-OK-" + UUID.randomUUID();

        ResponseEntity<Void> response = postSignedWebhook(paymentJson(endToEndId, charge.txid(), "200.00"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        BigDecimal balance = accountService.getById(customer.id()).balance();
        assertThat(balance).isEqualByComparingTo("200.00");
        assertThat(balance).isEqualByComparingTo(sumEntries(customer.id()));

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM webhook_events WHERE provider_event_id = ?", String.class, endToEndId);
        assertThat(status).isEqualTo("PROCESSED");
    }

    @Test
    void fiveParallelIdenticalWebhooksCreditAccountOnlyOnce() throws Exception {
        Account customer = accountService.create("Pix Parallel Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("150.00"));
        String endToEndId = "E2E-PARALLEL-" + UUID.randomUUID();
        String payload = paymentJson(endToEndId, charge.txid(), "150.00");
        String signature = signatureVerifier.signHex(payload.getBytes(StandardCharsets.UTF_8));

        int parallelism = 5;
        CountDownLatch ready = new CountDownLatch(parallelism);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpStatus>> futures = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(parallelism)) {
            for (int i = 0; i < parallelism; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    ResponseEntity<Void> res = restClient
                            .post()
                            .uri("/webhooks/pix")
                            .header(PixWebhookController.SIGNATURE_HEADER, signature)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(payload)
                            .retrieve()
                            .toBodilessEntity();
                    return HttpStatus.valueOf(res.getStatusCode().value());
                }));
            }
            ready.await();
            start.countDown();
            for (Future<HttpStatus> future : futures) {
                assertThat(future.get()).isEqualTo(HttpStatus.OK);
            }
        }

        Integer txCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE external_id = ?", Integer.class, endToEndId);
        Integer eventCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM webhook_events WHERE provider_event_id = ?", Integer.class, endToEndId);
        BigDecimal balance = accountService.getById(customer.id()).balance();

        assertThat(txCount).isEqualTo(1);
        assertThat(eventCount).isEqualTo(1);
        assertThat(balance).isEqualByComparingTo("150.00");
        assertThat(balance).isEqualByComparingTo(sumEntries(customer.id()));
    }

    @Test
    void recoversEventAfterSimulatedCrashFollowingWebhook200() {
        Account customer = accountService.create("Pix Recovery Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("80.00"));
        String endToEndId = "E2E-CRASH-" + UUID.randomUUID();

        doThrow(new RuntimeException("Simulated crash after durable ingestion"))
                .when(webhookEventProcessor)
                .processEventById(anyLong());

        ResponseEntity<Void> response = postSignedWebhook(paymentJson(endToEndId, charge.txid(), "80.00"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Evento foi persistido antes do 200, mas o processamento caiu antes de creditar.
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("0.00");
        String statusBeforeRetry = jdbcTemplate.queryForObject(
                "SELECT status FROM webhook_events WHERE provider_event_id = ?", String.class, endToEndId);
        assertThat(statusBeforeRetry).isEqualTo("RECEIVED");

        // Simula a rotina agendada retomando eventos RECEIVED/PENDING com FOR UPDATE SKIP LOCKED.
        reset(webhookEventProcessor);
        int processed = webhookEventProcessor.processPendingEvents();
        assertThat(processed).isGreaterThanOrEqualTo(1);

        String statusAfterRetry = jdbcTemplate.queryForObject(
                "SELECT status FROM webhook_events WHERE provider_event_id = ?", String.class, endToEndId);
        BigDecimal finalBalance = accountService.getById(customer.id()).balance();

        assertThat(statusAfterRetry).isEqualTo("PROCESSED");
        assertThat(finalBalance).isEqualByComparingTo("80.00");
        assertThat(finalBalance).isEqualByComparingTo(sumEntries(customer.id()));
    }

    @Test
    void marksUnknownTxidAsNeedsReviewWithoutCrediting() {
        String endToEndId = "E2E-UNKNOWN-" + UUID.randomUUID();

        ResponseEntity<Void> response = postSignedWebhook(paymentJson(endToEndId, "PIX-DOES-NOT-EXIST", "42.00"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM webhook_events WHERE provider_event_id = ?", String.class, endToEndId);
        Integer txCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE external_id = ?", Integer.class, endToEndId);

        assertThat(status).isEqualTo("NEEDS_REVIEW");
        assertThat(txCount).isEqualTo(0);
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
                {"eventType":"PAYMENT_RECEIVED","endToEndId":"%s","txid":"%s","amount":%s,"occurredAt":"2026-12-22T02:00:00Z"}
                """.formatted(endToEndId, txid, amount).trim();
    }

    private BigDecimal sumEntries(UUID accountId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM entries WHERE account_id = ?", BigDecimal.class, accountId);
        return sum != null ? sum : BigDecimal.ZERO;
    }
}
