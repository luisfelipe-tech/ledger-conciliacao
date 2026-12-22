package com.luisfelipe.ledger.simulator;

import com.luisfelipe.ledger.simulator.PixProviderSimulator.SimulatedPaymentResult;
import com.luisfelipe.ledger.simulator.PixProviderSimulator.SimulatedRefundResult;
import java.math.BigDecimal;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("demo")
@RequestMapping("/demo/simulator")
public class PixSimulatorController {

    private final PixProviderSimulator simulator;

    public PixSimulatorController(PixProviderSimulator simulator) {
        this.simulator = simulator;
    }

    @PostMapping("/pay/{txid}")
    public ResponseEntity<SimulatedPaymentResult> simulatePayment(
            @PathVariable String txid, @RequestBody SimulatePaymentRequest request) {
        SimulatedPaymentResult result = simulator.simulatePayment(
                txid,
                request.amount(),
                request.statementAmount(),
                request.dropWebhook(),
                request.deliveryCount(),
                request.duplicateInStatement());
        return ResponseEntity.ok(result);
    }

    @PostMapping("/refund/{endToEndId}")
    public ResponseEntity<SimulatedRefundResult> simulateRefund(
            @PathVariable String endToEndId, @RequestBody SimulateRefundRequest request) {
        SimulatedRefundResult result = simulator.simulateRefund(endToEndId, request.amount(), request.dropWebhook());
        return ResponseEntity.ok(result);
    }

    @GetMapping(value = "/statement", produces = "text/csv")
    public ResponseEntity<String> exportStatement() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(simulator.exportStatementCsv());
    }

    public record SimulatePaymentRequest(
            BigDecimal amount,
            BigDecimal statementAmount,
            boolean dropWebhook,
            int deliveryCount,
            boolean duplicateInStatement) {}

    public record SimulateRefundRequest(BigDecimal amount, boolean dropWebhook) {}
}
