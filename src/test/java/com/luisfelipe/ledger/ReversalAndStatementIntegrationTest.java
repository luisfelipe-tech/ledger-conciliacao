package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.CorrelationIdFilter;
import com.luisfelipe.ledger.api.ReversalResponse;
import com.luisfelipe.ledger.application.AccountEntryView;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.DepositService;
import com.luisfelipe.ledger.application.PagedResult;
import com.luisfelipe.ledger.application.TransferService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReversalAndStatementIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void reversesTransferIdempotentlyAndBlocksSecondReversalOrReversalOfReversal() {
        Account alice = accountService.create("Reversal Alice");
        Account bob = accountService.create("Reversal Bob");
        LedgerTransaction deposit = depositService.deposit(alice.id(), Money.of("100.00"), null);
        LedgerTransaction transfer = transferService.transfer(alice.id(), bob.id(), Money.of("40.00"));

        String idemKey = "rev-" + UUID.randomUUID();

        // 1. Estorno da transferência -> 201
        ResponseEntity<ReversalResponse> first = restClient
                .post()
                .uri("/transfers/{id}/reversal", transfer.id())
                .header("Idempotency-Key", idemKey)
                .retrieve()
                .toEntity(ReversalResponse.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(first.getBody()).isNotNull();
        ReversalResponse reversal = first.getBody();
        assertThat(reversal.reversesId()).isEqualTo(transfer.id());
        assertThat(reversal.debitedAccountId()).isEqualTo(bob.id());
        assertThat(reversal.creditedAccountId()).isEqualTo(alice.id());
        assertThat(reversal.amount()).isEqualByComparingTo("40.00");

        // 2. Repetição com mesma Idempotency-Key -> mesmo 201 e mesmo corpo
        ResponseEntity<ReversalResponse> replayed = restClient
                .post()
                .uri("/transfers/{id}/reversal", transfer.id())
                .header("Idempotency-Key", idemKey)
                .retrieve()
                .toEntity(ReversalResponse.class);
        assertThat(replayed.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(replayed.getBody()).isEqualTo(reversal);

        // 3. Segundo estorno com nova chave -> 409 Conflict (one_reversal_per_transaction)
        ResponseEntity<ProblemDetail> secondAttempt = postReversalExpectingProblem(transfer.id());
        assertThat(secondAttempt.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 4. Tentar estornar um REVERSAL ou um DEPOSIT -> 409 Conflict
        assertThat(postReversalExpectingProblem(reversal.id()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(postReversalExpectingProblem(deposit.id()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 5. Transferência inexistente -> 404 Not Found
        assertThat(postReversalExpectingProblem(UUID.randomUUID()).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        BigDecimal aliceBalance = accountService.getById(alice.id()).balance();
        BigDecimal bobBalance = accountService.getById(bob.id()).balance();
        assertThat(aliceBalance).isEqualByComparingTo("100.00");
        assertThat(bobBalance).isEqualByComparingTo("0.00");
        assertThat(aliceBalance).isEqualByComparingTo(sumEntries(alice.id()));
        assertThat(bobBalance).isEqualByComparingTo(sumEntries(bob.id()));
    }

    @Test
    void returnsUnprocessableWhenReversalTargetHasInsufficientBalance() {
        Account alice = accountService.create("Rev Low Alice");
        Account bob = accountService.create("Rev Low Bob");
        Account carol = accountService.create("Rev Low Carol");
        depositService.deposit(alice.id(), Money.of("100.00"), null);
        LedgerTransaction transfer = transferService.transfer(alice.id(), bob.id(), Money.of("60.00"));
        transferService.transfer(bob.id(), carol.id(), Money.of("50.00"));

        ResponseEntity<ProblemDetail> response = postReversalExpectingProblem(transfer.id());
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(accountService.getById(bob.id()).balance()).isEqualByComparingTo("10.00");
    }

    @Test
    void returnsPaginatedAccountEntriesAndHandlesMissingAccount() {
        Account alice = accountService.create("Entries Alice");
        Account bob = accountService.create("Entries Bob");
        depositService.deposit(alice.id(), Money.of("100.00"), null);
        transferService.transfer(alice.id(), bob.id(), Money.of("10.00"));
        transferService.transfer(alice.id(), bob.id(), Money.of("15.00"));

        ResponseEntity<PagedResult<AccountEntryView>> page0 = restClient
                .get()
                .uri("/accounts/{id}/entries?page=0&size=2", alice.id())
                .retrieve()
                .toEntity(new ParameterizedTypeReference<>() {});

        assertThat(page0.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page0.getBody()).isNotNull();
        assertThat(page0.getBody().items()).hasSize(2);
        assertThat(page0.getBody().totalElements()).isEqualTo(3);
        assertThat(page0.getBody().totalPages()).isEqualTo(2);

        ResponseEntity<PagedResult<AccountEntryView>> page1 = restClient
                .get()
                .uri("/accounts/{id}/entries?page=1&size=2", alice.id())
                .retrieve()
                .toEntity(new ParameterizedTypeReference<>() {});
        assertThat(page1.getBody()).isNotNull();
        assertThat(page1.getBody().items()).hasSize(1);
        assertThat(page1.getBody().items().getFirst().amount()).isEqualByComparingTo("100.00");

        ResponseEntity<ProblemDetail> missing = restClient
                .get()
                .uri("/accounts/{id}/entries", UUID.randomUUID())
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void exposesActuatorHealthAndPropagatesCorrelationIdHeader() {
        String customCorrId = "corr-" + UUID.randomUUID();
        ResponseEntity<Map<String, Object>> health = restClient
                .get()
                .uri("/actuator/health")
                .header(CorrelationIdFilter.HEADER_NAME, customCorrId)
                .retrieve()
                .toEntity(new ParameterizedTypeReference<>() {});

        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).containsEntry("status", "UP");
        assertThat(health.getHeaders().getFirst(CorrelationIdFilter.HEADER_NAME))
                .isEqualTo(customCorrId);

        ResponseEntity<Map<String, Object>> autoCorr =
                restClient.get().uri("/actuator/health").retrieve().toEntity(new ParameterizedTypeReference<>() {});
        assertThat(autoCorr.getHeaders().getFirst(CorrelationIdFilter.HEADER_NAME))
                .isNotBlank();
    }

    private ResponseEntity<ProblemDetail> postReversalExpectingProblem(UUID transferId) {
        return restClient
                .post()
                .uri("/transfers/{id}/reversal", transferId)
                .header("Idempotency-Key", "rev-" + UUID.randomUUID())
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
    }

    private BigDecimal sumEntries(UUID accountId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM entries WHERE account_id = ?", BigDecimal.class, accountId);
        return sum != null ? sum : BigDecimal.ZERO;
    }
}
