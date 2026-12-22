package com.luisfelipe.ledger.domain;

public enum ReconciliationStatus {
    MATCHED,
    MISSING_IN_LEDGER,
    MISSING_IN_STATEMENT,
    AMOUNT_MISMATCH,
    DUPLICATED
}
