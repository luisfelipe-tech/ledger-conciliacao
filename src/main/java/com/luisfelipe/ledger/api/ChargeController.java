package com.luisfelipe.ledger.api;

import com.luisfelipe.ledger.application.ChargeService;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.PixCharge;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/charges")
public class ChargeController {

    private final ChargeService chargeService;

    public ChargeController(ChargeService chargeService) {
        this.chargeService = chargeService;
    }

    @PostMapping
    public ResponseEntity<ChargeResponse> create(@Valid @RequestBody CreateChargeRequest request) {
        PixCharge charge = chargeService.create(request.accountId(), Money.of(request.amount()));
        return ResponseEntity.created(URI.create("/charges/" + charge.txid())).body(ChargeResponse.from(charge));
    }
}
