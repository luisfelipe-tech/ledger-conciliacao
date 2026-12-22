package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.PixCharge;
import java.util.Optional;

public interface PixChargeRepository {

    PixCharge save(PixCharge charge);

    Optional<PixCharge> findByTxid(String txid);
}
