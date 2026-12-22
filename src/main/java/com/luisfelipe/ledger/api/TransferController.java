package com.luisfelipe.ledger.api;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/transfers")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping
    public ResponseEntity<TransferResponse> create(@Valid @RequestBody CreateTransferRequest request) {
        LedgerTransaction transaction =
                transferService.transfer(request.fromAccountId(), request.toAccountId(), Money.of(request.amount()));
        return ResponseEntity.created(URI.create("/transfers/" + transaction.id()))
                .body(TransferResponse.from(transaction));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransferResponse> getById(@PathVariable UUID id) {
        LedgerTransaction transaction = transferService.getById(id);
        return ResponseEntity.ok(TransferResponse.from(transaction));
    }
}
