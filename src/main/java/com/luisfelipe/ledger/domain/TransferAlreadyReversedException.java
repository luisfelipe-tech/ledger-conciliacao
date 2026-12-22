package com.luisfelipe.ledger.domain;

import java.util.UUID;

public class TransferAlreadyReversedException extends DomainException {

    public TransferAlreadyReversedException(UUID transferId) {
        super("Transfer already reversed: " + transferId);
    }
}
