package com.luisfelipe.ledger.domain;

public class DuplicateStatementImportException extends DomainException {

    public DuplicateStatementImportException(String fileHash) {
        super("Statement file already imported: " + fileHash);
    }
}
