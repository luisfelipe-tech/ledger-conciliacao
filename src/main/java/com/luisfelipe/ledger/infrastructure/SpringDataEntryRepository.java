package com.luisfelipe.ledger.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataEntryRepository extends JpaRepository<EntryJpaEntity, Long> {}
