package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.ExternalLedgerEntry;
import com.luisfelipe.ledger.application.LedgerTransactionRepository;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.DuplicateExternalIdException;
import com.luisfelipe.ledger.domain.Entry;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JpaLedgerTransactionRepository implements LedgerTransactionRepository {

    private final SpringDataTransactionRepository transactionRepository;
    private final SpringDataEntryRepository entryRepository;
    private final JdbcTemplate jdbcTemplate;

    public JpaLedgerTransactionRepository(
            SpringDataTransactionRepository transactionRepository,
            SpringDataEntryRepository entryRepository,
            JdbcTemplate jdbcTemplate) {
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.jdbcTemplate = jdbcTemplate;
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

    @Override
    public List<ExternalLedgerEntry> findExternalTransactionsBetween(Instant from, Instant to) {
        return jdbcTemplate.query(
                "SELECT t.id AS transaction_id, t.external_id, e.account_id AS customer_account_id, "
                        + "e.amount AS signed_customer_amount, t.created_at "
                        + "FROM transactions t "
                        + "JOIN entries e ON e.transaction_id = t.id "
                        + "WHERE t.type IN ('DEPOSIT', 'REFUND') "
                        + "AND t.external_id IS NOT NULL "
                        + "AND e.account_id <> ? "
                        + "AND t.created_at >= ? AND t.created_at <= ?",
                (rs, rowNum) -> new ExternalLedgerEntry(
                        rs.getObject("transaction_id", UUID.class),
                        rs.getString("external_id"),
                        rs.getObject("customer_account_id", UUID.class),
                        rs.getBigDecimal("signed_customer_amount"),
                        rs.getTimestamp("created_at").toInstant()),
                Account.SYSTEM_ACCOUNT_ID,
                Timestamp.from(from),
                Timestamp.from(to));
    }

    @Override
    public Optional<ExternalLedgerEntry> findExternalTransactionByExternalId(String externalId) {
        List<ExternalLedgerEntry> rows = jdbcTemplate.query(
                "SELECT t.id AS transaction_id, t.external_id, e.account_id AS customer_account_id, "
                        + "e.amount AS signed_customer_amount, t.created_at "
                        + "FROM transactions t "
                        + "JOIN entries e ON e.transaction_id = t.id "
                        + "WHERE t.type IN ('DEPOSIT', 'REFUND') "
                        + "AND t.external_id = ? "
                        + "AND e.account_id <> ?",
                (rs, rowNum) -> new ExternalLedgerEntry(
                        rs.getObject("transaction_id", UUID.class),
                        rs.getString("external_id"),
                        rs.getObject("customer_account_id", UUID.class),
                        rs.getBigDecimal("signed_customer_amount"),
                        rs.getTimestamp("created_at").toInstant()),
                externalId,
                Account.SYSTEM_ACCOUNT_ID);
        return rows.stream().findFirst();
    }

    @Override
    public BigDecimal sumRefundedAmount(UUID originalTransactionId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(ABS(e.amount)), 0) "
                        + "FROM transactions t "
                        + "JOIN entries e ON e.transaction_id = t.id "
                        + "WHERE t.type = 'REFUND' "
                        + "AND t.reverses_id = ? "
                        + "AND e.account_id <> ?",
                BigDecimal.class,
                originalTransactionId,
                Account.SYSTEM_ACCOUNT_ID);
        return sum != null ? sum : BigDecimal.ZERO;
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
