package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.application.IdempotencyResult;
import com.luisfelipe.ledger.application.IdempotencyService;
import com.luisfelipe.ledger.application.ReversalService;
import com.luisfelipe.ledger.application.TransferService;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/transfers")
public class TransferController {

    private static final String CREATE_ENDPOINT = "POST /transfers";

    private final TransferService transferService;
    private final ReversalService reversalService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    public TransferController(
            TransferService transferService,
            ReversalService reversalService,
            IdempotencyService idempotencyService,
            ObjectMapper objectMapper) {
        this.transferService = transferService;
        this.reversalService = reversalService;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<TransferResponse> create(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        Money amount = Money.of(request.amount());
        String canonicalBody = request.fromAccountId()
                + "|"
                + request.toAccountId()
                + "|"
                + amount.amount().toPlainString();

        IdempotencyResult result = idempotencyService.execute(idempotencyKey, CREATE_ENDPOINT, canonicalBody, () -> {
            LedgerTransaction transaction =
                    transferService.transfer(request.fromAccountId(), request.toAccountId(), amount);
            TransferResponse response = TransferResponse.from(transaction);
            return IdempotencyResult.created(objectMapper.writeValueAsString(response));
        });

        TransferResponse response = objectMapper.readValue(result.body(), TransferResponse.class);
        return ResponseEntity.status(result.status())
                .location(URI.create("/transfers/" + response.id()))
                .body(response);
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransferResponse> getById(@PathVariable UUID id) {
        LedgerTransaction transaction = transferService.getById(id);
        return ResponseEntity.ok(TransferResponse.from(transaction));
    }

    @PostMapping("/{id}/reversal")
    public ResponseEntity<ReversalResponse> reverse(
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String idempotencyKey) {
        String endpoint = "POST /transfers/" + id + "/reversal";
        IdempotencyResult result = idempotencyService.execute(idempotencyKey, endpoint, id.toString(), () -> {
            LedgerTransaction reversal = reversalService.reverseTransfer(id);
            ReversalResponse response = ReversalResponse.from(reversal);
            return IdempotencyResult.created(objectMapper.writeValueAsString(response));
        });

        ReversalResponse response = objectMapper.readValue(result.body(), ReversalResponse.class);
        return ResponseEntity.status(result.status())
                .location(URI.create("/transfers/" + id + "/reversal"))
                .body(response);
    }
}
