package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.ChargeResponse;
import com.luisfelipe.ledger.api.CreateChargeRequest;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.domain.Account;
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
class ChargeApiIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void createsChargeForCustomerAccount() {
        Account customer = accountService.create("Charge Customer");

        ResponseEntity<ChargeResponse> created = restClient
                .post()
                .uri("/charges")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChargeRequest(customer.id(), new BigDecimal("125.50")))
                .retrieve()
                .toEntity(ChargeResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).isNotNull();
        ChargeResponse body = created.getBody();
        assertThat(body.txid()).isNotBlank();
        assertThat(body.accountId()).isEqualTo(customer.id());
        assertThat(body.amount()).isEqualByComparingTo("125.50");
        assertThat(body.createdAt()).isNotNull();
        assertThat(created.getHeaders().getLocation()).hasToString("/charges/" + body.txid());
    }

    @Test
    void returnsNotFoundForMissingAccount() {
        ResponseEntity<ProblemDetail> response =
                postChargeExpectingProblem(new CreateChargeRequest(UUID.randomUUID(), new BigDecimal("10.00")));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void returnsBadRequestForSystemAccountOrInvalidAmount() {
        Account customer = accountService.create("Invalid Charge Customer");

        assertThat(postChargeExpectingProblem(
                                new CreateChargeRequest(Account.SYSTEM_ACCOUNT_ID, new BigDecimal("10.00")))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(postChargeExpectingProblem(new CreateChargeRequest(customer.id(), new BigDecimal("10.001")))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(postChargeExpectingProblem(new CreateChargeRequest(customer.id(), new BigDecimal("-5.00")))
                        .getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<ProblemDetail> postChargeExpectingProblem(CreateChargeRequest request) {
        return restClient
                .post()
                .uri("/charges")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));
    }
}
