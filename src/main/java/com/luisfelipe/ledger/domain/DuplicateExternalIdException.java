package com.luisfelipe.ledger.domain;

public class DuplicateExternalIdException extends DomainException {

    public DuplicateExternalIdException(String externalId) {
        super("Transaction already exists for externalId: " + externalId);
    }
}
