package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.LedgerTransactionRepository;
import com.luisfelipe.ledger.domain.DuplicateExternalIdException;
import com.luisfelipe.ledger.domain.Entry;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

@Repository
public class JpaLedgerTransactionRepository implements LedgerTransactionRepository {

    private final SpringDataTransactionRepository transactionRepository;
    private final SpringDataEntryRepository entryRepository;

    public JpaLedgerTransactionRepository(
            SpringDataTransactionRepository transactionRepository, SpringDataEntryRepository entryRepository) {
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
    }

    @Override
    public LedgerTransaction save(LedgerTransaction transaction) {
        try {
            transactionRepository.saveAndFlush(TransactionJpaEntity.fromDomain(transaction));
        } catch (DataIntegrityViolationException ex) {
            if (transaction.externalId() != null && isExternalIdUniqueViolation(ex)) {
                throw new DuplicateExternalIdException(transaction.externalId());
            }
            throw ex;
        }

        List<EntryJpaEntity> entryEntities =
                transaction.entries().stream().map(EntryJpaEntity::fromDomain).toList();
        List<Entry> savedEntries = entryRepository.saveAllAndFlush(entryEntities).stream()
                .map(EntryJpaEntity::toDomain)
                .toList();

        return new LedgerTransaction(
                transaction.id(),
                transaction.type(),
                transaction.reversesId(),
                transaction.externalId(),
                transaction.createdAt(),
                savedEntries);
    }

    @Override
    public Optional<LedgerTransaction> findById(UUID id) {
        return transactionRepository.findById(id).map(txEntity -> {
            List<Entry> entries = entryRepository.findByTransactionIdOrderByIdAsc(id).stream()
                    .map(EntryJpaEntity::toDomain)
                    .toList();
            return txEntity.toDomain(entries);
        });
    }

    @Override
    public boolean existsByExternalId(String externalId) {
        return transactionRepository.existsByExternalId(externalId);
    }

    private boolean isExternalIdUniqueViolation(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains("external_id")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
