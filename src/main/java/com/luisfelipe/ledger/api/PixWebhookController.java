package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.application.PixWebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/webhooks/pix")
public class PixWebhookController {

    public static final String SIGNATURE_HEADER = "X-Pix-Signature";

    private final PixWebhookService pixWebhookService;

    public PixWebhookController(PixWebhookService pixWebhookService) {
        this.pixWebhookService = pixWebhookService;
    }

    @PostMapping
    public ResponseEntity<Void> receive(
            @RequestHeader(value = SIGNATURE_HEADER, required = false) String signature, @RequestBody byte[] rawBody) {
        pixWebhookService.receive(rawBody, signature);
        return ResponseEntity.ok().build();
    }
}
