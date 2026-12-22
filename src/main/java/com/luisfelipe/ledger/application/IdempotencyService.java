package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.IdempotencyKeyConflictException;
import com.luisfelipe.ledger.domain.OperationInProgressException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdempotencyService {

    public static final int MAX_KEY_LENGTH = 100;
    private static final String PG_LOCK_NOT_AVAILABLE = "55P03";

    private final IdempotencyKeyRepository repository;
    private final Duration lockTimeout;

    public IdempotencyService(
            IdempotencyKeyRepository repository, @Value("${ledger.lock-timeout:2s}") Duration lockTimeout) {
        this.repository = repository;
        this.lockTimeout = lockTimeout;
    }

    @Transactional
    public IdempotencyResult execute(
            String key, String endpoint, String canonicalBody, Supplier<IdempotencyResult> action) {
        String validKey = validateKey(key);
        String requestHash = sha256Hex(endpoint + "\n" + canonicalBody);

        repository.setLocalLockTimeout(lockTimeout);

        boolean inserted = executeHandlingLockTimeout(() -> repository.tryInsert(validKey, requestHash));
        if (!inserted) {
            IdempotencyRecord existing = repository
                    .findByKey(validKey)
                    .orElseThrow(() ->
                            new OperationInProgressException("Concurrent operation in progress for key: " + validKey));
            if (!existing.requestHash().equals(requestHash)) {
                throw new IdempotencyKeyConflictException(validKey);
            }
            if (existing.responseStatus() == null || existing.responseBody() == null) {
                throw new OperationInProgressException("Concurrent operation in progress for key: " + validKey);
            }
            return new IdempotencyResult(existing.responseStatus(), existing.responseBody(), true);
        }

        IdempotencyResult result = executeHandlingLockTimeout(action);
        repository.saveResponse(validKey, result.status(), result.body());
        return result;
    }

    private <T> T executeHandlingLockTimeout(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (PessimisticLockingFailureException ex) {
            throw new OperationInProgressException("Lock timeout while processing request");
        } catch (RuntimeException ex) {
            if (isLockNotAvailable(ex)) {
                throw new OperationInProgressException("Lock timeout while processing request");
            }
            throw ex;
        }
    }

    private boolean isLockNotAvailable(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SQLException sqlEx && PG_LOCK_NOT_AVAILABLE.equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private String validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new DomainException("Idempotency-Key header must not be blank");
        }
        String trimmed = key.trim();
        if (trimmed.length() > MAX_KEY_LENGTH) {
            throw new DomainException("Idempotency-Key must have at most " + MAX_KEY_LENGTH + " characters");
        }
        return trimmed;
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
