package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.CreateTransferRequest;
import com.luisfelipe.ledger.api.TransferResponse;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.DepositService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.Money;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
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
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "ledger.lock-timeout=300ms")
class IdempotencyIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void fiveParallelRequestsWithSameKeyCreateOneTransactionAndTwoEntries() throws Exception {
        Account from = accountService.create("Idem Source");
        Account to = accountService.create("Idem Target");
        depositService.deposit(from.id(), Money.of("100.00"), null);

        String key = "idem-parallel-" + UUID.randomUUID();
        CreateTransferRequest request = new CreateTransferRequest(from.id(), to.id(), new BigDecimal("35.00"));

        int parallelism = 5;
        CountDownLatch ready = new CountDownLatch(parallelism);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<TransferResponse>>> futures = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(parallelism)) {
            for (int i = 0; i < parallelism; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return restClient
                            .post()
                            .uri("/transfers")
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(request)
                            .retrieve()
                            .toEntity(TransferResponse.class);
                }));
            }
            ready.await();
            start.countDown();

            List<TransferResponse> responses = new ArrayList<>();
            for (Future<ResponseEntity<TransferResponse>> future : futures) {
                ResponseEntity<TransferResponse> entity = future.get();
                assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.CREATED);
                assertThat(entity.getBody()).isNotNull();
                responses.add(entity.getBody());
            }

            TransferResponse first = responses.getFirst();
            assertThat(responses).allMatch(r -> r.equals(first));

            Integer txCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM transactions WHERE id = ?", Integer.class, first.id());
            Integer entryCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM entries WHERE transaction_id = ?", Integer.class, first.id());
            Integer transferEntriesForTarget = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM entries WHERE account_id = ?", Integer.class, to.id());

            assertThat(txCount).isEqualTo(1);
            assertThat(entryCount).isEqualTo(2);
            assertThat(transferEntriesForTarget).isEqualTo(1);
        }

        BigDecimal fromBalance = accountService.getById(from.id()).balance();
        BigDecimal toBalance = accountService.getById(to.id()).balance();
        assertThat(fromBalance).isEqualByComparingTo("65.00");
        assertThat(toBalance).isEqualByComparingTo("35.00");
        assertThat(fromBalance).isEqualByComparingTo(sumEntries(from.id()));
        assertThat(toBalance).isEqualByComparingTo(sumEntries(to.id()));
    }

    @Test
    void returnsUnprocessableWhenKeyReusedWithDifferentBody() {
        Account from = accountService.create("Hash Conflict Source");
        Account to = accountService.create("Hash Conflict Target");
        depositService.deposit(from.id(), Money.of("100.00"), null);

        String key = "idem-conflict-" + UUID.randomUUID();
        ResponseEntity<TransferResponse> first = restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateTransferRequest(from.id(), to.id(), new BigDecimal("10.00")))
                .retrieve()
                .toEntity(TransferResponse.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<ProblemDetail> second = restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateTransferRequest(from.id(), to.id(), new BigDecimal("20.00")))
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));

        assertThat(second.getStatusCode().value()).isEqualTo(422);
        assertThat(second.getBody()).isNotNull();
        assertThat(second.getBody().getStatus()).isEqualTo(422);
        assertThat(accountService.getById(from.id()).balance()).isEqualByComparingTo("90.00");
    }

    @Test
    void returnsBadRequestWhenIdempotencyKeyMissingOrBlank() {
        Account from = accountService.create("Missing Key Source");
        Account to = accountService.create("Missing Key Target");
        depositService.deposit(from.id(), Money.of("50.00"), null);
        CreateTransferRequest request = new CreateTransferRequest(from.id(), to.id(), new BigDecimal("10.00"));

        ResponseEntity<ProblemDetail> missing = restClient
                .post()
                .uri("/transfers")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<ProblemDetail> blank = restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", "   ")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void rollsBackKeyOnBusinessFailureSoRetryCanSucceed() {
        Account from = accountService.create("Retry Source");
        Account to = accountService.create("Retry Target");
        String key = "idem-retry-" + UUID.randomUUID();
        CreateTransferRequest request = new CreateTransferRequest(from.id(), to.id(), new BigDecimal("30.00"));

        ResponseEntity<ProblemDetail> failed = restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(failed.getStatusCode().value()).isEqualTo(422);

        depositService.deposit(from.id(), Money.of("50.00"), null);

        ResponseEntity<TransferResponse> retried = restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toEntity(TransferResponse.class);
        assertThat(retried.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(accountService.getById(from.id()).balance()).isEqualByComparingTo("20.00");
        assertThat(accountService.getById(to.id()).balance()).isEqualByComparingTo("30.00");
    }

    @Test
    void returnsConflictWhenIdempotencyKeyLockTimesOut() throws Exception {
        Account from = accountService.create("Key Lock Timeout Source");
        Account to = accountService.create("Key Lock Timeout Target");
        depositService.deposit(from.id(), Money.of("50.00"), null);

        String key = "idem-timeout-" + UUID.randomUUID();

        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement stmt =
                    holder.prepareStatement("INSERT INTO idempotency_keys (idem_key, request_hash) VALUES (?, ?)")) {
                stmt.setString(1, key);
                stmt.setString(2, "a".repeat(64));
                stmt.executeUpdate();
            }

            ResponseEntity<ProblemDetail> response = restClient
                    .post()
                    .uri("/transfers")
                    .header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CreateTransferRequest(from.id(), to.id(), new BigDecimal("10.00")))
                    .exchange((req, res) ->
                            ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            holder.rollback();
        }
    }

    @Test
    void returnsConflictWhenAccountRowLockTimesOutDuringTransferAction() throws Exception {
        Account from = accountService.create("Account Lock Timeout Source");
        Account to = accountService.create("Account Lock Timeout Target");
        depositService.deposit(from.id(), Money.of("50.00"), null);

        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement stmt = holder.prepareStatement("SELECT id FROM accounts WHERE id = ? FOR UPDATE")) {
                stmt.setObject(1, from.id());
                stmt.executeQuery();
            }

            ResponseEntity<ProblemDetail> response = restClient
                    .post()
                    .uri("/transfers")
                    .header("Idempotency-Key", "idem-acct-lock-" + UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CreateTransferRequest(from.id(), to.id(), new BigDecimal("10.00")))
                    .exchange((req, res) ->
                            ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            holder.rollback();
        }
    }

    private BigDecimal sumEntries(UUID accountId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM entries WHERE account_id = ?", BigDecimal.class, accountId);
        return sum != null ? sum : BigDecimal.ZERO;
    }
}
