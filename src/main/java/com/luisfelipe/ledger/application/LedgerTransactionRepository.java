package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.LedgerTransaction;
import java.util.Optional;
import java.util.UUID;

public interface LedgerTransactionRepository {

    LedgerTransaction save(LedgerTransaction transaction);

    Optional<LedgerTransaction> findById(UUID id);

    boolean existsByExternalId(String externalId);
}
