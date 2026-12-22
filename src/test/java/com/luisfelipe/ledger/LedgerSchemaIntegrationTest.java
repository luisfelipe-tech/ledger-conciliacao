package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class LedgerSchemaIntegrationTest {

    private static final UUID SYSTEM_ACCOUNT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void seedsSystemExternalWorldAccount() {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT id, name, type, balance FROM accounts WHERE id = ?", SYSTEM_ACCOUNT_ID);

        assertThat(row.get("name")).isEqualTo("external-world");
        assertThat(row.get("type")).isEqualTo("SYSTEM");
        assertThat((BigDecimal) row.get("balance")).isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsInvalidAccountType() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO accounts (id, name, type) VALUES (?, ?, ?)",
                        UUID.randomUUID(),
                        "Invalid",
                        "INTERNAL"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsNegativeBalanceForCustomerAccount() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO accounts (id, name, type, balance) VALUES (?, ?, ?, ?)",
                        UUID.randomUUID(),
                        "Alice",
                        "CUSTOMER",
                        new BigDecimal("-0.01")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("no_negative_balance");
    }

    @Test
    void allowsNegativeBalanceForSystemAccount() {
        UUID systemId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO accounts (id, name, type, balance) VALUES (?, ?, ?, ?)",
                systemId,
                "test-system",
                "SYSTEM",
                new BigDecimal("-500.00"));

        BigDecimal balance =
                jdbcTemplate.queryForObject("SELECT balance FROM accounts WHERE id = ?", BigDecimal.class, systemId);
        assertThat(balance).isEqualByComparingTo("-500.00");
    }

    @Test
    void rejectsInvalidTransactionType() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO transactions (id, type) VALUES (?, ?)", UUID.randomUUID(), "WITHDRAW"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsTransactionWithNonExistentReversesId() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO transactions (id, type, reverses_id) VALUES (?, ?, ?)",
                        UUID.randomUUID(),
                        "REVERSAL",
                        UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void enforcesUniqueExternalIdWhileAllowingMultipleNulls() {
        String externalId = "E2E-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO transactions (id, type, external_id) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                "DEPOSIT",
                externalId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO transactions (id, type, external_id) VALUES (?, ?, ?)",
                        UUID.randomUUID(),
                        "DEPOSIT",
                        externalId))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", UUID.randomUUID(), "TRANSFER");
        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", UUID.randomUUID(), "TRANSFER");
    }

    @Test
    void allowsOnlyOneReversalPerTransactionButAllowsMultipleRefunds() {
        UUID originalTxId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", originalTxId, "TRANSFER");

        jdbcTemplate.update(
                "INSERT INTO transactions (id, type, reverses_id) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                "REVERSAL",
                originalTxId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO transactions (id, type, reverses_id) VALUES (?, ?, ?)",
                        UUID.randomUUID(),
                        "REVERSAL",
                        originalTxId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("one_reversal_per_transaction");

        UUID depositTxId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", depositTxId, "DEPOSIT");
        jdbcTemplate.update(
                "INSERT INTO transactions (id, type, reverses_id) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                "REFUND",
                depositTxId);
        jdbcTemplate.update(
                "INSERT INTO transactions (id, type, reverses_id) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                "REFUND",
                depositTxId);
    }

    @Test
    void rejectsZeroAmountEntry() {
        UUID accountId = createCustomerAccount("Zero Amount Test");
        UUID txId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", txId, "DEPOSIT");

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                        txId,
                        accountId,
                        BigDecimal.ZERO))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsEntryWithUnknownTransactionOrAccount() {
        UUID accountId = createCustomerAccount("FK Test");
        UUID txId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", txId, "DEPOSIT");

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                        UUID.randomUUID(),
                        accountId,
                        new BigDecimal("10.00")))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                        txId,
                        UUID.randomUUID(),
                        new BigDecimal("10.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsDuplicateIdempotencyKey() {
        String key = "idem-" + UUID.randomUUID();
        String hash = "a".repeat(64);
        jdbcTemplate.update(
                "INSERT INTO idempotency_keys (idem_key, request_hash, response_status, response_body) "
                        + "VALUES (?, ?, ?, ?::jsonb)",
                key,
                hash,
                201,
                "{\"ok\":true}");

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO idempotency_keys (idem_key, request_hash) VALUES (?, ?)", key, hash))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsUpdateAndDeleteOnEntries() {
        UUID accountId = createCustomerAccount("Immutable Entry Test");
        UUID txId = createBalancedDeposit(accountId, new BigDecimal("50.00"));
        Long entryId = jdbcTemplate.queryForObject(
                "SELECT id FROM entries WHERE transaction_id = ? LIMIT 1", Long.class, txId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "UPDATE entries SET amount = ? WHERE id = ?", new BigDecimal("99.00"), entryId))
                .hasMessageContaining("ledger is immutable");

        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM entries WHERE id = ?", entryId))
                .hasMessageContaining("ledger is immutable");
    }

    @Test
    void rejectsUpdateAndDeleteOnTransactions() {
        UUID txId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", txId, "DEPOSIT");

        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE transactions SET type = 'TRANSFER' WHERE id = ?", txId))
                .hasMessageContaining("ledger is immutable");

        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM transactions WHERE id = ?", txId))
                .hasMessageContaining("ledger is immutable");
    }

    @Test
    void acceptsBalancedTransactionAndRejectsUnbalancedTransactionAtCommit() {
        UUID accountId = createCustomerAccount("Zero Sum Test");
        UUID balancedTxId = createBalancedDeposit(accountId, new BigDecimal("100.00"));

        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT SUM(amount) FROM entries WHERE transaction_id = ?", BigDecimal.class, balancedTxId);
        assertThat(sum).isEqualByComparingTo("0.00");

        UUID unbalancedTxId = UUID.randomUUID();
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                    jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", unbalancedTxId, "DEPOSIT");
                    jdbcTemplate.update(
                            "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                            unbalancedTxId,
                            accountId,
                            new BigDecimal("100.00"));
                    jdbcTemplate.update(
                            "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                            unbalancedTxId,
                            SYSTEM_ACCOUNT_ID,
                            new BigDecimal("-90.00"));
                }))
                .rootCause()
                .hasMessageContaining("unbalanced transaction " + unbalancedTxId);
    }

    private UUID createCustomerAccount(String name) {
        UUID accountId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO accounts (id, name, type) VALUES (?, ?, 'CUSTOMER')", accountId, name);
        return accountId;
    }

    private UUID createBalancedDeposit(UUID customerAccountId, BigDecimal amount) {
        UUID txId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("INSERT INTO transactions (id, type) VALUES (?, ?)", txId, "DEPOSIT");
            jdbcTemplate.update(
                    "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                    txId,
                    SYSTEM_ACCOUNT_ID,
                    amount.negate());
            jdbcTemplate.update(
                    "INSERT INTO entries (transaction_id, account_id, amount) VALUES (?, ?, ?)",
                    txId,
                    customerAccountId,
                    amount);
        });
        return txId;
    }
}
