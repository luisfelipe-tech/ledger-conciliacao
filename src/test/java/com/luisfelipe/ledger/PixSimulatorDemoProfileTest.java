package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.api.ReconciliationResponse;
import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.ChargeService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.PixCharge;
import com.luisfelipe.ledger.domain.ReconciliationStatus;
import com.luisfelipe.ledger.domain.ResolutionStatus;
import com.luisfelipe.ledger.simulator.PixProviderSimulator;
import com.luisfelipe.ledger.simulator.PixSimulatorController.SimulatePaymentRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

@ActiveProfiles("demo")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PixSimulatorDemoProfileTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AccountService accountService;

    @Autowired
    private ChargeService chargeService;

    @Autowired
    private PixProviderSimulator simulator;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        simulator.clear();
        this.restClient =
                RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void simulatesDroppedWebhookAndRecoversPaymentViaStatementReconciliation() {
        Instant from = Instant.now().minus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

        Account customer = accountService.create("Demo Customer");
        PixCharge charge = chargeService.create(customer.id(), Money.of("120.00"));

        // Simula pagamento cujo webhook nunca chegou (dropWebhook = true)
        ResponseEntity<PixProviderSimulator.SimulatedPaymentResult> simResponse = restClient
                .post()
                .uri("/demo/simulator/pay/{txid}", charge.txid())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new SimulatePaymentRequest(new BigDecimal("120.00"), null, true, 0, false))
                .retrieve()
                .toEntity(PixProviderSimulator.SimulatedPaymentResult.class);
        assertThat(simResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("0.00");

        // Exporta extrato CSV do simulador
        String csv =
                restClient.get().uri("/demo/simulator/statement").retrieve().body(String.class);
        assertThat(csv).contains(charge.txid());

        Instant to = Instant.now().plus(1, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

        // Concilia e recupera automaticamente o pagamento perdido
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
            assertThat(item.txid()).isEqualTo(charge.txid());
            assertThat(item.status()).isEqualTo(ReconciliationStatus.MISSING_IN_LEDGER);
            assertThat(item.resolutionStatus()).isEqualTo(ResolutionStatus.AUTO_RESOLVED);
        });
        assertThat(accountService.getById(customer.id()).balance()).isEqualByComparingTo("120.00");
    }
}
