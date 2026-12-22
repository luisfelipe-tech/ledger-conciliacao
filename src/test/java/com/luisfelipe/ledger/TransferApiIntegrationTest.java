package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.CreateTransferRequest;
import com.luisfelipe.ledger.api.TransferResponse;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.DepositService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.Money;
import java.math.BigDecimal;
import java.util.UUID;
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
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TransferApiIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    @Autowired
    private DepositService depositService;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void createsAndFetchesTransfer() {
        Account alice = accountService.create("Alice Transfer");
        Account bob = accountService.create("Bob Transfer");
        depositService.deposit(alice.id(), Money.of("100.00"), null);

        ResponseEntity<TransferResponse> created = restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", "transfer-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateTransferRequest(alice.id(), bob.id(), new BigDecimal("40.50")))
                .retrieve()
                .toEntity(TransferResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).isNotNull();
        TransferResponse body = created.getBody();
        assertThat(body.fromAccountId()).isEqualTo(alice.id());
        assertThat(body.toAccountId()).isEqualTo(bob.id());
        assertThat(body.amount()).isEqualByComparingTo("40.50");
        assertThat(created.getHeaders().getLocation()).hasToString("/transfers/" + body.id());

        ResponseEntity<TransferResponse> fetched =
                restClient.get().uri("/transfers/{id}", body.id()).retrieve().toEntity(TransferResponse.class);

        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(body);
        assertThat(accountService.getById(alice.id()).balance()).isEqualByComparingTo("59.50");
        assertThat(accountService.getById(bob.id()).balance()).isEqualByComparingTo("40.50");
    }

    @Test
    void returnsUnprocessableWhenBalanceIsInsufficient() {
        Account alice = accountService.create("Alice Low Balance");
        Account bob = accountService.create("Bob Low Balance");
        depositService.deposit(alice.id(), Money.of("20.00"), null);

        ResponseEntity<ProblemDetail> response =
                postTransferExpectingProblem(new CreateTransferRequest(alice.id(), bob.id(), new BigDecimal("25.00")));

        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(422);
    }

    @Test
    void returnsNotFoundForMissingAccountOrTransfer() {
        Account alice = accountService.create("Alice Missing Target");
        depositService.deposit(alice.id(), Money.of("20.00"), null);

        ResponseEntity<ProblemDetail> missingAccount = postTransferExpectingProblem(
                new CreateTransferRequest(alice.id(), UUID.randomUUID(), new BigDecimal("10.00")));
        assertThat(missingAccount.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<ProblemDetail> missingTransfer = restClient
                .get()
                .uri("/transfers/{id}", UUID.randomUUID())
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
        assertThat(missingTransfer.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void returnsBadRequestForSameAccountSystemAccountOrInvalidAmount() {
        Account alice = accountService.create("Alice Invalid");
        Account bob = accountService.create("Bob Invalid");
        depositService.deposit(alice.id(), Money.of("50.00"), null);

        assertThat(postTransferExpectingProblem(
                                new CreateTransferRequest(alice.id(), alice.id(), new BigDecimal("10.00")))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(postTransferExpectingProblem(
                                new CreateTransferRequest(Account.SYSTEM_ACCOUNT_ID, bob.id(), new BigDecimal("10.00")))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(postTransferExpectingProblem(
                                new CreateTransferRequest(alice.id(), bob.id(), new BigDecimal("10.001")))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<ProblemDetail> postTransferExpectingProblem(CreateTransferRequest request) {
        return restClient
                .post()
                .uri("/transfers")
                .header("Idempotency-Key", "transfer-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
    }
}
