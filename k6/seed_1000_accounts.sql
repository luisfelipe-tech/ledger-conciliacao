-- Populates 1,000 customer accounts with R$ 10,000.00 initial balance each,
-- backed by balanced DEPOSIT transactions and entries (accounts.balance == SUM(entries.amount)).
DO $$
DECLARE
    i INT;
    v_acc_id UUID;
    v_tx_id UUID;
BEGIN
    FOR i IN 1..1000 LOOP
        v_acc_id := gen_random_uuid();
        v_tx_id := gen_random_uuid();

        INSERT INTO accounts (id, name, type, balance)
        VALUES (v_acc_id, 'k6-account-' || i, 'CUSTOMER', 10000.00);

        INSERT INTO transactions (id, type)
        VALUES (v_tx_id, 'DEPOSIT');

        INSERT INTO entries (transaction_id, account_id, amount)
        VALUES
            (v_tx_id, '00000000-0000-0000-0000-000000000001', -10000.00),
            (v_tx_id, v_acc_id, 10000.00);
    END LOOP;
END $$;
