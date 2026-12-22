package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.AdjustmentRequest;
import com.luisfelipe.ledger.api.PixWebhookController;
import com.luisfelipe.ledger.api.ReconciliationItemResponse;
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
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReconciliationIntegrationTest {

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
    void detectsAllDivergencesAutoResolvesMissingPaymentAndIgnoresInternalTransfers() {
        Instant from = Instant.now().minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

        Account alice = accountService.create("Recon Alice");
        Account bob = accountService.create("Recon Bob");

        // 1. MATCHED
        String matchedId = "E2E-MATCH-" + UUID.randomUUID();
        PixCharge matchedCharge = chargeService.create(alice.id(), Money.of("100.00"));
        depositService.deposit(alice.id(), Money.of("100.00"), matchedId);

        // 2. AMOUNT_MISMATCH (ledger tem 50.00, extrato diz 65.00)
        String mismatchId = "E2E-MISMATCH-" + UUID.randomUUID();
        PixCharge mismatchCharge = chargeService.create(alice.id(), Money.of("50.00"));
        depositService.deposit(alice.id(), Money.of("50.00"), mismatchId);

        // 3. MISSING_IN_STATEMENT (existe no ledger, falta no CSV)
        String missingInStatementId = "E2E-ONLY-LEDGER-" + UUID.randomUUID();
        depositService.deposit(alice.id(), Money.of("30.00"), missingInStatementId);

        // 4. Transferência interna no período (NÃO deve aparecer na conciliação)
        transferService.transfer(alice.id(), bob.id(), Money.of("20.00"));

        // 5. MISSING_IN_LEDGER com txid conhecido (deve ser auto-creditado uma única vez)
        String missingInLedgerId = "E2E-ONLY-CSV-" + UUID.randomUUID();
        PixCharge missingCharge = chargeService.create(bob.id(), Money.of("75.00"));

        // 6. MISSING_IN_LEDGER com txid desconhecido (vai para NEEDS_REVIEW)
        String unknownTxidExternalId = "E2E-UNKNOWN-TXID-" + UUID.randomUUID();

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant to = now.plus(1, ChronoUnit.MINUTES);

        String csv = String.join(
                "\n",
                "external_id,end_to_end_id,txid,amount,occurred_at",
                matchedId + "," + matchedId + "," + matchedCharge.txid() + ",100.00," + now,
                matchedId + "," + matchedId + "," + matchedCharge.txid() + ",100.00," + now,
                mismatchId + "," + mismatchId + "," + mismatchCharge.txid() + ",65.00," + now,
                missingInLedgerId + "," + missingInLedgerId + "," + missingCharge.txid() + ",75.00," + now,
                unknownTxidExternalId + "," + unknownTxidExternalId + ",PIX-UNKNOWN,40.00," + now);

        ResponseEntity<ReconciliationResponse> response = postCsv(csv, from, to);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        ReconciliationResponse body = response.getBody();
        assertThat(response.getHeaders().getLocation()).hasToString("/reconciliations/" + body.id());

        // Confere GET /reconciliations/{id}
        ResponseEntity<ReconciliationResponse> fetched = restClient
                .get()
                .uri("/reconciliations/{id}", body.id())
                .retrieve()
                .toEntity(ReconciliationResponse.class);
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isNotNull();
        assertThat(fetched.getBody().items()).hasSize(body.items().size());

        // Confere cada divergência plantada
        assertThat(body.items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(matchedId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.MATCHED);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.NONE);
        });
        assertThat(body.items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(matchedId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.DUPLICATED);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.IGNORED);
        });
        assertThat(body.items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(mismatchId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.AMOUNT_MISMATCH);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.NEEDS_REVIEW);
        });
        assertThat(body.items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(missingInLedgerId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.MISSING_IN_LEDGER);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.AUTO_RESOLVED);
            assertThat(item.resolvedTransactionId()).isNotNull();
        });
        assertThat(body.items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(unknownTxidExternalId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.MISSING_IN_LEDGER);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.NEEDS_REVIEW);
        });
        assertThat(body.items()).anySatisfy(item -> {
            assertThat(item.externalId()).isEqualTo(missingInStatementId);
            assertThat(item.status()).isEqualTo(ReconciliationStatus.MISSING_IN_STATEMENT);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.NEEDS_REVIEW);
        });

        // Bob recebeu 20.00 (transferência) + 75.00 (auto-resolvido pela conciliação) = 95.00
        BigDecimal bobBalance = accountService.getById(bob.id()).balance();
        BigDecimal aliceBalance = accountService.getById(alice.id()).balance();
        assertThat(bobBalance).isEqualByComparingTo("95.00");
        assertThat(aliceBalance).isEqualByComparingTo("160.00");
        assertThat(bobBalance).isEqualByComparingTo(sumEntries(bob.id()));
        assertThat(aliceBalance).isEqualByComparingTo(sumEntries(alice.id()));

        // Se o webhook atrasado do pagamento já recuperado chegar depois, NÃO credita de novo!
        String lateWebhook =
                """
                {"eventType":"PAYMENT_RECEIVED","endToEndId":"%s","txid":"%s","amount":75.00,"occurredAt":"%s"}
                """.formatted(missingInLedgerId, missingCharge.txid(), now).trim();
        String sig = signatureVerifier.signHex(lateWebhook.getBytes(StandardCharsets.UTF_8));
        ResponseEntity<Void> webhookRes = restClient
                .post()
                .uri("/webhooks/pix")
                .header(PixWebhookController.SIGNATURE_HEADER, sig)
                .contentType(MediaType.APPLICATION_JSON)
                .body(lateWebhook)
                .retrieve()
                .toBodilessEntity();
        assertThat(webhookRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(accountService.getById(bob.id()).balance()).isEqualByComparingTo("95.00");
    }

    @Test
    void rejectsDuplicateCsvFileWithConflictAndSupportsMultipartUpload() {
        Instant from = Instant.now().minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant to = now.plus(1, ChronoUnit.MINUTES);

        Account customer = accountService.create("Multipart Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("45.00"));
        String extId = "E2E-MP-" + UUID.randomUUID();

        String csv = "external_id,end_to_end_id,txid,amount,occurred_at\n" + extId + "," + extId + "," + charge.txid()
                + ",45.00," + now;

        MultiValueMap<String, Object> multipart = new LinkedMultiValueMap<>();
        multipart.add("file", new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "statement.csv";
            }
        });

        ResponseEntity<ReconciliationResponse> first = restClient
                .post()
                .uri("/reconciliations?from={from}&to={to}", from.toString(), to.toString())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(multipart)
                .retrieve()
                .toEntity(ReconciliationResponse.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<ProblemDetail> duplicate = restClient
                .post()
                .uri("/reconciliations?from={from}&to={to}", from.toString(), to.toString())
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("45.00");
    }

    @Test
    void adjustsAmountMismatchAndRejectsNegativeResultOrRepeatedAdjustment() {
        Instant from = Instant.now().minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        Account alice = accountService.create("Adjust Alice");
        Account bob = accountService.create("Adjust Bob");

        // Mismatch positivo: ledger 50.00, extrato 65.00 (+15.00)
        String posId = "E2E-ADJ-POS-" + UUID.randomUUID();
        depositService.deposit(alice.id(), Money.of("50.00"), posId);

        // Mismatch negativo sem saldo: ledger 50.00, extrato 20.00 (-30.00), mas bob transfere 40.00 antes (fica com
        // 10.00)
        String negId = "E2E-ADJ-NEG-" + UUID.randomUUID();
        depositService.deposit(bob.id(), Money.of("50.00"), negId);
        transferService.transfer(bob.id(), alice.id(), Money.of("40.00"));

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant to = now.plus(1, ChronoUnit.MINUTES);

        String csv = String.join(
                "\n",
                "external_id,end_to_end_id,txid,amount,occurred_at",
                posId + "," + posId + ",TX1,65.00," + now,
                negId + "," + negId + ",TX2,20.00," + now);

        ReconciliationResponse recon = postCsv(csv, from, to).getBody();
        assertThat(recon).isNotNull();
        Map<String, ReconciliationItemResponse> byExternalId = recon.items().stream()
                .collect(Collectors.toMap(ReconciliationItemResponse::externalId, Function.identity()));

        // Ajuste positivo passa (201)
        ReconciliationItemResponse posItem = byExternalId.get(posId);
        ResponseEntity<ReconciliationItemResponse> adjusted = restClient
                .post()
                .uri("/reconciliations/{id}/items/{itemId}/adjustment", recon.id(), posItem.id())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdjustmentRequest("Provider settled 65.00 instead of 50.00"))
                .retrieve()
                .toEntity(ReconciliationItemResponse.class);
        assertThat(adjusted.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(adjusted.getBody()).isNotNull();
        assertThat(adjusted.getBody().resolutionStatus()).isEqualTo(ResolutionStatus.ADJUSTED);
        assertThat(adjusted.getBody().resolvedTransactionId()).isNotNull();

        // Alice tinha 50 + 40 = 90; após ajuste de +15 -> 105.00
        BigDecimal aliceBalance = accountService.getById(alice.id()).balance();
        assertThat(aliceBalance).isEqualByComparingTo("105.00");
        assertThat(aliceBalance).isEqualByComparingTo(sumEntries(alice.id()));

        // Repetir ajuste no mesmo item -> 409 Conflict
        ResponseEntity<ProblemDetail> repeatedAdjust = restClient
                .post()
                .uri("/reconciliations/{id}/items/{itemId}/adjustment", recon.id(), posItem.id())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdjustmentRequest("Duplicate adjustment"))
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(repeatedAdjust.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // Ajuste negativo que negativaria Bob (saldo 10.00, ajuste -30.00) -> 422
        ReconciliationItemResponse negItem = byExternalId.get(negId);
        ResponseEntity<ProblemDetail> negativeAdjust = restClient
                .post()
                .uri("/reconciliations/{id}/items/{itemId}/adjustment", recon.id(), negItem.id())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdjustmentRequest("Provider settled 20.00 instead of 50.00"))
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(negativeAdjust.getStatusCode().value()).isEqualTo(422);
        assertThat(accountService.getById(bob.id()).balance()).isEqualByComparingTo("10.00");
    }

    private ResponseEntity<ReconciliationResponse> postCsv(String csv, Instant from, Instant to) {
        return restClient
                .post()
                .uri("/reconciliations?from={from}&to={to}", from.toString(), to.toString())
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv)
                .retrieve()
                .toEntity(ReconciliationResponse.class);
    }

    private BigDecimal sumEntries(UUID accountId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM entries WHERE account_id = ?", BigDecimal.class, accountId);
        return sum != null ? sum : BigDecimal.ZERO;
    }
}
