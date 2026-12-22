package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.IdempotencyKeyRepository;
import com.luisfelipe.ledger.application.IdempotencyRecord;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcIdempotencyKeyRepository implements IdempotencyKeyRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcIdempotencyKeyRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void setLocalLockTimeout(Duration timeout) {
        long millis = Math.max(1L, timeout.toMillis());
        jdbcTemplate.execute("SET LOCAL lock_timeout = '" + millis + "ms'");
    }

    @Override
    public boolean tryInsert(String key, String requestHash) {
        int inserted = jdbcTemplate.update(
                "INSERT INTO idempotency_keys (idem_key, request_hash) VALUES (?, ?) "
                        + "ON CONFLICT (idem_key) DO NOTHING",
                key,
                requestHash);
        return inserted == 1;
    }

    @Override
    public Optional<IdempotencyRecord> findByKey(String key) {
        List<IdempotencyRecord> rows = jdbcTemplate.query(
                "SELECT idem_key, request_hash, response_status, response_body::text "
                        + "FROM idempotency_keys WHERE idem_key = ?",
                (rs, rowNum) -> new IdempotencyRecord(
                        rs.getString("idem_key"),
                        rs.getString("request_hash"),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("response_body")),
                key);
        return rows.stream().findFirst();
    }

    @Override
    public void saveResponse(String key, int status, String responseBody) {
        jdbcTemplate.update(
                "UPDATE idempotency_keys SET response_status = ?, response_body = CAST(? AS jsonb) "
                        + "WHERE idem_key = ?",
                status,
                responseBody,
                key);
    }
}
