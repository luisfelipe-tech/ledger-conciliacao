CREATE TABLE statement_imports (
    id           UUID PRIMARY KEY,
    file_hash    CHAR(64) NOT NULL UNIQUE,
    period_from  TIMESTAMPTZ NOT NULL,
    period_to    TIMESTAMPTZ NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE statement_lines (
    id                       UUID PRIMARY KEY,
    import_id                UUID NOT NULL REFERENCES statement_imports(id),
    external_id              VARCHAR(100),
    end_to_end_id            VARCHAR(100),
    txid                     VARCHAR(64),
    statement_amount         NUMERIC(19,2),
    ledger_amount            NUMERIC(19,2),
    occurred_at              TIMESTAMPTZ,
    status                   VARCHAR(30) NOT NULL CHECK (
                                 status IN ('MATCHED','MISSING_IN_LEDGER','MISSING_IN_STATEMENT','AMOUNT_MISMATCH','DUPLICATED')
                             ),
    resolution_status        VARCHAR(30) NOT NULL CHECK (
                                 resolution_status IN ('NONE','AUTO_RESOLVED','NEEDS_REVIEW','ADJUSTED','IGNORED')
                             ),
    resolved_transaction_id  UUID REFERENCES transactions(id),
    justification            TEXT
);
CREATE INDEX idx_statement_lines_import ON statement_lines (import_id);
