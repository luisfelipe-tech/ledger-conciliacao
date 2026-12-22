package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.WebhookEventRepository;
import com.luisfelipe.ledger.domain.WebhookEvent;
import com.luisfelipe.ledger.domain.WebhookEventStatus;
import com.luisfelipe.ledger.domain.WebhookEventType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcWebhookEventRepository implements WebhookEventRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcWebhookEventRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<Long> recordIfAbsent(WebhookEventType eventType, String providerEventId, String payloadJson) {
        List<Long> ids = jdbcTemplate.query(
                "INSERT INTO webhook_events (event_type, provider_event_id, payload, status) "
                        + "VALUES (?, ?, CAST(? AS jsonb), 'RECEIVED') "
                        + "ON CONFLICT (event_type, provider_event_id) DO NOTHING "
                        + "RETURNING id",
                (rs, rowNum) -> rs.getLong("id"),
                eventType.name(),
                providerEventId,
                payloadJson);
        return ids.stream().findFirst();
    }

    @Override
    public Optional<WebhookEvent> findByIdForUpdateSkipLocked(long id) {
        List<WebhookEvent> rows = jdbcTemplate.query(
                "SELECT id, event_type, provider_event_id, payload::text, status, last_error, "
                        + "received_at, processed_at "
                        + "FROM webhook_events "
                        + "WHERE id = ? AND status IN ('RECEIVED', 'PENDING') "
                        + "FOR UPDATE SKIP LOCKED",
                this::mapRow,
                id);
        return rows.stream().findFirst();
    }

    @Override
    public List<WebhookEvent> findPendingForUpdateSkipLocked(int limit) {
        return jdbcTemplate.query(
                "SELECT id, event_type, provider_event_id, payload::text, status, last_error, "
                        + "received_at, processed_at "
                        + "FROM webhook_events "
                        + "WHERE status IN ('RECEIVED', 'PENDING') "
                        + "ORDER BY id ASC "
                        + "FOR UPDATE SKIP LOCKED "
                        + "LIMIT ?",
                this::mapRow,
                limit);
    }

    @Override
    public void markProcessed(long id, Instant processedAt) {
        jdbcTemplate.update(
                "UPDATE webhook_events SET status = 'PROCESSED', last_error = NULL, processed_at = ? WHERE id = ?",
                Timestamp.from(processedAt),
                id);
    }

    @Override
    public void markNeedsReview(long id, String reason) {
        jdbcTemplate.update(
                "UPDATE webhook_events SET status = 'NEEDS_REVIEW', last_error = ? WHERE id = ?", reason, id);
    }

    @Override
    public void markPending(long id, String reason) {
        jdbcTemplate.update("UPDATE webhook_events SET status = 'PENDING', last_error = ? WHERE id = ?", reason, id);
    }

    private WebhookEvent mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp receivedTs = rs.getTimestamp("received_at");
        Timestamp processedTs = rs.getTimestamp("processed_at");
        return new WebhookEvent(
                rs.getLong("id"),
                WebhookEventType.valueOf(rs.getString("event_type")),
                rs.getString("provider_event_id"),
                rs.getString("payload"),
                WebhookEventStatus.valueOf(rs.getString("status")),
                rs.getString("last_error"),
                receivedTs != null ? receivedTs.toInstant() : null,
                processedTs != null ? processedTs.toInstant() : null);
    }
}
