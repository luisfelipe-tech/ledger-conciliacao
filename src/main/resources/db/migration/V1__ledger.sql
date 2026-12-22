CREATE TABLE accounts (
    id          UUID PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    type        VARCHAR(10)  NOT NULL CHECK (type IN ('CUSTOMER','SYSTEM')),
    balance     NUMERIC(19,2) NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT no_negative_balance CHECK (type = 'SYSTEM' OR balance >= 0)
);

CREATE TABLE transactions (
    id           UUID PRIMARY KEY,
    type         VARCHAR(10) NOT NULL
                 CHECK (type IN ('DEPOSIT','TRANSFER','REVERSAL','REFUND','ADJUSTMENT')),
    reverses_id  UUID REFERENCES transactions(id),
    external_id  VARCHAR(100) UNIQUE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE entries (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id  UUID NOT NULL REFERENCES transactions(id),
    account_id      UUID NOT NULL REFERENCES accounts(id),
    amount          NUMERIC(19,2) NOT NULL CHECK (amount <> 0)
);
CREATE INDEX idx_entries_account ON entries (account_id, id);
CREATE INDEX idx_entries_transaction ON entries (transaction_id);
CREATE UNIQUE INDEX one_reversal_per_transaction
    ON transactions (reverses_id) WHERE type = 'REVERSAL';

CREATE TABLE idempotency_keys (
    idem_key         VARCHAR(100) PRIMARY KEY,
    request_hash     CHAR(64) NOT NULL,
    response_status  INT,
    response_body    JSONB,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO accounts (id, name, type)
VALUES ('00000000-0000-0000-0000-000000000001', 'external-world', 'SYSTEM');

CREATE FUNCTION reject_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ledger is immutable';
END $$;

CREATE TRIGGER entries_immutable BEFORE UPDATE OR DELETE ON entries
    FOR EACH ROW EXECUTE FUNCTION reject_change();
CREATE TRIGGER transactions_immutable BEFORE UPDATE OR DELETE ON transactions
    FOR EACH ROW EXECUTE FUNCTION reject_change();

CREATE FUNCTION check_zero_sum() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (SELECT SUM(amount) FROM entries
        WHERE transaction_id = NEW.transaction_id) <> 0 THEN
        RAISE EXCEPTION 'unbalanced transaction %', NEW.transaction_id;
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER entries_zero_sum AFTER INSERT ON entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_zero_sum();
