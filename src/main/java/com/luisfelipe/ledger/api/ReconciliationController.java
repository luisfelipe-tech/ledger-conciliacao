package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.application.ReconciliationService;
import com.luisfelipe.ledger.domain.StatementImport;
import com.luisfelipe.ledger.domain.StatementLine;
import jakarta.validation.Valid;
import java.io.IOException;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/reconciliations")
public class ReconciliationController {

    private final ReconciliationService reconciliationService;

    public ReconciliationController(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @PostMapping(consumes = {"text/csv", MediaType.TEXT_PLAIN_VALUE})
    public ResponseEntity<ReconciliationResponse> reconcileCsvBody(
            @RequestParam("from") OffsetDateTime from,
            @RequestParam("to") OffsetDateTime to,
            @RequestBody byte[] csvBytes) {
        StatementImport result = reconciliationService.reconcile(csvBytes, from.toInstant(), to.toInstant());
        return ResponseEntity.created(URI.create("/reconciliations/" + result.id()))
                .body(ReconciliationResponse.from(result));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ReconciliationResponse> reconcileMultipart(
            @RequestParam("from") OffsetDateTime from,
            @RequestParam("to") OffsetDateTime to,
            @RequestPart("file") MultipartFile file)
            throws IOException {
        StatementImport result = reconciliationService.reconcile(file.getBytes(), from.toInstant(), to.toInstant());
        return ResponseEntity.created(URI.create("/reconciliations/" + result.id()))
                .body(ReconciliationResponse.from(result));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ReconciliationResponse> getById(@PathVariable UUID id) {
        StatementImport result = reconciliationService.getById(id);
        return ResponseEntity.ok(ReconciliationResponse.from(result));
    }

    @PostMapping("/{id}/items/{itemId}/adjustment")
    public ResponseEntity<ReconciliationItemResponse> adjustMismatch(
            @PathVariable UUID id, @PathVariable UUID itemId, @Valid @RequestBody AdjustmentRequest request) {
        StatementLine adjusted = reconciliationService.adjustMismatch(id, itemId, request.justification());
        return ResponseEntity.created(URI.create("/reconciliations/" + id + "/items/" + itemId + "/adjustment"))
                .body(ReconciliationItemResponse.from(adjusted));
    }
}
