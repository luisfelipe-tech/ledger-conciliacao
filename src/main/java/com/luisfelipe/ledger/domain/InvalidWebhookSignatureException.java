package com.luisfelipe.ledger.domain;

public class InvalidWebhookSignatureException extends DomainException {

    public InvalidWebhookSignatureException() {
        super("Invalid webhook signature");
    }
}
