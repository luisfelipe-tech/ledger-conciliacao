package com.luisfelipe.ledger.infrastructure;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataTransactionRepository extends JpaRepository<TransactionJpaEntity, UUID> {

    boolean existsByExternalId(String externalId);
}
