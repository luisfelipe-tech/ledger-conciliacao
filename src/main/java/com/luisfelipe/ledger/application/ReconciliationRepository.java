package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.StatementImport;
import com.luisfelipe.ledger.domain.StatementLine;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReconciliationRepository {

    void insertImport(StatementImport statementImport);

    void saveLines(List<StatementLine> lines);

    Optional<StatementImport> findImportById(UUID id);

    Optional<StatementLine> findLineForUpdate(UUID importId, UUID lineId);

    boolean markAdjustedIfNeedsReview(UUID lineId, UUID adjustmentTransactionId, String justification);
}
