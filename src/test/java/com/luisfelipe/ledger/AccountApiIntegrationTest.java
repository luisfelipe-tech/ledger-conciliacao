package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.AccountResponse;
import com.luisfelipe.ledger.api.CreateAccountRequest;
import com.luisfelipe.ledger.domain.AccountType;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
class AccountApiIntegrationTest {

    @LocalServerPort
    private int port;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void createsAndFetchesCustomerAccount() {
        ResponseEntity<AccountResponse> created = restClient
                .post()
                .uri("/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateAccountRequest("Alice Silva"))
                .retrieve()
                .toEntity(AccountResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).isNotNull();
        AccountResponse body = created.getBody();
        assertThat(body.id()).isNotNull();
        assertThat(body.name()).isEqualTo("Alice Silva");
        assertThat(body.type()).isEqualTo(AccountType.CUSTOMER);
        assertThat(body.balance()).isEqualByComparingTo("0.00");
        assertThat(body.createdAt()).isNotNull();
        assertThat(created.getHeaders().getLocation()).hasToString("/accounts/" + body.id());

        ResponseEntity<AccountResponse> fetched =
                restClient.get().uri("/accounts/{id}", body.id()).retrieve().toEntity(AccountResponse.class);

        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isNotNull();
        assertThat(fetched.getBody().id()).isEqualTo(body.id());
        assertThat(fetched.getBody().name()).isEqualTo("Alice Silva");
        assertThat(fetched.getBody().balance()).isEqualByComparingTo("0.00");
    }

    @Test
    void returnsBadRequestProblemDetailWhenNameIsBlank() {
        ResponseEntity<ProblemDetail> response = restClient
                .post()
                .uri("/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateAccountRequest("   "))
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(400);
        assertThat(response.getBody().getTitle()).isEqualTo("Invalid Request");
    }

    @Test
    void returnsNotFoundProblemDetailWhenAccountDoesNotExist() {
        UUID missingId = UUID.randomUUID();
        ResponseEntity<ProblemDetail> response = restClient
                .get()
                .uri("/accounts/{id}", missingId)
                .exchange(
                        (req, res) -> ResponseEntity.status(res.getStatusCode()).body(res.bodyTo(ProblemDetail.class)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(404);
        assertThat(response.getBody().getDetail()).contains(missingId.toString());
    }
}
