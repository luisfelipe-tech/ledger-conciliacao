package com.luisfelipe.ledger.domain;

import java.util.UUID;

public class ReconciliationNotFoundException extends DomainException {

    public ReconciliationNotFoundException(UUID id) {
        super("Reconciliation resource not found: " + id);
    }
}
