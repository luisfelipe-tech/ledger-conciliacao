package com.luisfelipe.ledger.infrastructure;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataEntryRepository extends JpaRepository<EntryJpaEntity, Long> {

    List<EntryJpaEntity> findByTransactionIdOrderByIdAsc(UUID transactionId);
}
