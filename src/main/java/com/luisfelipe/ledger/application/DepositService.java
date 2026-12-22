package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepositService {

    private final AccountRepository accountRepository;
    private final LedgerTransactionRepository transactionRepository;

    public DepositService(AccountRepository accountRepository, LedgerTransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public LedgerTransaction deposit(UUID accountId, Money amount, String externalId) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        if (Account.SYSTEM_ACCOUNT_ID.equals(accountId)) {
            throw new DomainException("Cannot deposit into system account");
        }

        Account account = accountRepository
                .findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        if (!account.isCustomer()) {
            throw new DomainException("Deposits are only allowed for customer accounts");
        }

        LedgerTransaction transaction = LedgerTransaction.deposit(
                account.id(), amount, externalId, Instant.now().truncatedTo(ChronoUnit.MICROS));
        LedgerTransaction saved = transactionRepository.save(transaction);

        account.credit(amount);
        accountRepository.save(account);
        return saved;
    }
}
