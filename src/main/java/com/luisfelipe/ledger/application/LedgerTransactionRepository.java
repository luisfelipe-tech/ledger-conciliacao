package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.LedgerTransaction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LedgerTransactionRepository {

    LedgerTransaction save(LedgerTransaction transaction);

    Optional<LedgerTransaction> findById(UUID id);

    boolean existsByExternalId(String externalId);

    List<ExternalLedgerEntry> findExternalTransactionsBetween(Instant from, Instant to);

    Optional<ExternalLedgerEntry> findExternalTransactionByExternalId(String externalId);

    BigDecimal sumRefundedAmount(UUID originalTransactionId);

    boolean existsReversalFor(UUID originalTransactionId);

    PagedResult<AccountEntryView> findAccountEntries(UUID accountId, int page, int size);
}
