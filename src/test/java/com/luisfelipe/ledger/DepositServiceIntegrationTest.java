package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.DepositService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.DuplicateExternalIdException;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.TransactionType;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DepositServiceIntegrationTest {

    @Autowired
    private AccountService accountService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void depositsIntoCustomerAccountWithoutUpdatingSystemAccountBalance() {
        Account customer = accountService.create("Bob Deposit");
        String externalId = "E2E-" + UUID.randomUUID();

        LedgerTransaction tx = depositService.deposit(customer.id(), Money.of("150.25"), externalId);

        assertThat(tx.type()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(tx.externalId()).isEqualTo(externalId);
        assertThat(tx.entries()).hasSize(2);

        Account updated = accountService.getById(customer.id());
        assertThat(updated.balance()).isEqualByComparingTo("150.25");

        BigDecimal entriesSum = jdbcTemplate.queryForObject(
                "SELECT SUM(amount) FROM entries WHERE account_id = ?", BigDecimal.class, customer.id());
        assertThat(entriesSum).isEqualByComparingTo(updated.balance());

        BigDecimal txSum = jdbcTemplate.queryForObject(
                "SELECT SUM(amount) FROM entries WHERE transaction_id = ?", BigDecimal.class, tx.id());
        assertThat(txSum).isEqualByComparingTo("0.00");

        BigDecimal systemBalance = jdbcTemplate.queryForObject(
                "SELECT balance FROM accounts WHERE id = ?", BigDecimal.class, Account.SYSTEM_ACCOUNT_ID);
        assertThat(systemBalance).isEqualByComparingTo("0.00");
    }

    @Test
    void allowsDepositsWithNullExternalId() {
        Account customer = accountService.create("Null ExternalId");

        depositService.deposit(customer.id(), Money.of("10.00"), null);
        depositService.deposit(customer.id(), Money.of("20.50"), null);

        Account updated = accountService.getById(customer.id());
        assertThat(updated.balance()).isEqualByComparingTo("30.50");
    }

    @Test
    void translatesDuplicateExternalIdToDomainExceptionWithoutCreditingTwice() {
        Account customer = accountService.create("Duplicate ExternalId");
        String externalId = "E2E-" + UUID.randomUUID();

        depositService.deposit(customer.id(), Money.of("75.00"), externalId);

        assertThatThrownBy(() -> depositService.deposit(customer.id(), Money.of("75.00"), externalId))
                .isInstanceOf(DuplicateExternalIdException.class)
                .hasMessageContaining(externalId);

        Account updated = accountService.getById(customer.id());
        assertThat(updated.balance()).isEqualByComparingTo("75.00");
    }

    @Test
    void rejectsDepositIntoNonExistentAccount() {
        assertThatThrownBy(() -> depositService.deposit(UUID.randomUUID(), Money.of("10.00"), null))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void rejectsDepositIntoSystemAccount() {
        assertThatThrownBy(() -> depositService.deposit(Account.SYSTEM_ACCOUNT_ID, Money.of("10.00"), null))
                .isInstanceOf(DomainException.class);
    }
}
