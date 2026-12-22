package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.ReconciliationRepository;
import com.luisfelipe.ledger.domain.DuplicateStatementImportException;
import com.luisfelipe.ledger.domain.ReconciliationStatus;
import com.luisfelipe.ledger.domain.ResolutionStatus;
import com.luisfelipe.ledger.domain.StatementImport;
import com.luisfelipe.ledger.domain.StatementLine;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcReconciliationRepository implements ReconciliationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcReconciliationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insertImport(StatementImport statementImport) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO statement_imports (id, file_hash, period_from, period_to, created_at) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    statementImport.id(),
                    statementImport.fileHash(),
                    Timestamp.from(statementImport.periodFrom()),
                    Timestamp.from(statementImport.periodTo()),
                    Timestamp.from(statementImport.createdAt()));
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateStatementImportException(statementImport.fileHash());
        }
    }

    @Override
    public void saveLines(List<StatementLine> lines) {
        for (StatementLine line : lines) {
            jdbcTemplate.update(
                    "INSERT INTO statement_lines (id, import_id, external_id, end_to_end_id, txid, "
                            + "statement_amount, ledger_amount, occurred_at, status, resolution_status, "
                            + "resolved_transaction_id, justification) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    line.id(),
                    line.importId(),
                    line.externalId(),
                    line.endToEndId(),
                    line.txid(),
                    line.statementAmount(),
                    line.ledgerAmount(),
                    line.occurredAt() != null ? Timestamp.from(line.occurredAt()) : null,
                    line.status().name(),
                    line.resolutionStatus().name(),
                    line.resolvedTransactionId(),
                    line.justification());
        }
    }

    @Override
    public Optional<StatementImport> findImportById(UUID id) {
        List<StatementImport> imports = jdbcTemplate.query(
                "SELECT id, file_hash, period_from, period_to, created_at FROM statement_imports WHERE id = ?",
                (rs, rowNum) -> new StatementImport(
                        rs.getObject("id", UUID.class),
                        rs.getString("file_hash"),
                        rs.getTimestamp("period_from").toInstant(),
                        rs.getTimestamp("period_to").toInstant(),
                        rs.getTimestamp("created_at").toInstant(),
                        List.of()),
                id);
        if (imports.isEmpty()) {
            return Optional.empty();
        }
        StatementImport header = imports.getFirst();
        List<StatementLine> lines = jdbcTemplate.query(
                "SELECT id, import_id, external_id, end_to_end_id, txid, statement_amount, ledger_amount, "
                        + "occurred_at, status, resolution_status, resolved_transaction_id, justification "
                        + "FROM statement_lines WHERE import_id = ? ORDER BY occurred_at NULLS LAST, id",
                this::mapLine,
                id);
        return Optional.of(new StatementImport(
                header.id(), header.fileHash(), header.periodFrom(), header.periodTo(), header.createdAt(), lines));
    }

    @Override
    public Optional<StatementLine> findLineForUpdate(UUID importId, UUID lineId) {
        List<StatementLine> rows = jdbcTemplate.query(
                "SELECT id, import_id, external_id, end_to_end_id, txid, statement_amount, ledger_amount, "
                        + "occurred_at, status, resolution_status, resolved_transaction_id, justification "
                        + "FROM statement_lines WHERE import_id = ? AND id = ? FOR UPDATE",
                this::mapLine,
                importId,
                lineId);
        return rows.stream().findFirst();
    }

    @Override
    public boolean markAdjustedIfNeedsReview(UUID lineId, UUID adjustmentTransactionId, String justification) {
        int updated = jdbcTemplate.update(
                "UPDATE statement_lines "
                        + "SET resolution_status = 'ADJUSTED', resolved_transaction_id = ?, justification = ? "
                        + "WHERE id = ? AND resolution_status = 'NEEDS_REVIEW'",
                adjustmentTransactionId,
                justification,
                lineId);
        return updated == 1;
    }

    private StatementLine mapLine(ResultSet rs, int rowNum) throws SQLException {
        Timestamp occurredTs = rs.getTimestamp("occurred_at");
        return new StatementLine(
                rs.getObject("id", UUID.class),
                rs.getObject("import_id", UUID.class),
                rs.getString("external_id"),
                rs.getString("end_to_end_id"),
                rs.getString("txid"),
                rs.getBigDecimal("statement_amount"),
                rs.getBigDecimal("ledger_amount"),
                occurredTs != null ? occurredTs.toInstant() : null,
                ReconciliationStatus.valueOf(rs.getString("status")),
                ResolutionStatus.valueOf(rs.getString("resolution_status")),
                rs.getObject("resolved_transaction_id", UUID.class),
                rs.getString("justification"));
    }
}
