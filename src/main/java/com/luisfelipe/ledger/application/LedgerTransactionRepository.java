package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.LedgerTransaction;

public interface LedgerTransactionRepository {

    LedgerTransaction save(LedgerTransaction transaction);

    boolean existsByExternalId(String externalId);
}
