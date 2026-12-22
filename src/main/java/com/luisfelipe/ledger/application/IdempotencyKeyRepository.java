package com.luisfelipe.ledger.application;

import java.time.Duration;
import java.util.Optional;

public interface IdempotencyKeyRepository {

    void setLocalLockTimeout(Duration timeout);

    boolean tryInsert(String key, String requestHash);

    Optional<IdempotencyRecord> findByKey(String key);

    void saveResponse(String key, int status, String responseBody);
}
