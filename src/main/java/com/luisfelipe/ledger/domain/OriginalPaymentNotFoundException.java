package com.luisfelipe.ledger.domain;

public class OriginalPaymentNotFoundException extends DomainException {

    public OriginalPaymentNotFoundException(String endToEndId) {
        super("Original payment not found for endToEndId: " + endToEndId);
    }
}
