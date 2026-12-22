package com.luisfelipe.ledger.domain;

import java.math.BigDecimal;

public class RefundLimitExceededException extends DomainException {

    public RefundLimitExceededException(String endToEndId, BigDecimal paymentAmount, BigDecimal attemptedTotal) {
        super("Refund limit exceeded for payment " + endToEndId + ": payment=" + paymentAmount + ", attemptedTotal="
                + attemptedTotal);
    }
}
