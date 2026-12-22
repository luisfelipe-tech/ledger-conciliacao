package com.luisfelipe.ledger.domain;

public class OperationInProgressException extends DomainException {

    public OperationInProgressException(String message) {
        super(message);
    }
}
