package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.TransactionNotFoundException;
import com.luisfelipe.ledger.domain.TransactionType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransferService {

    private final AccountRepository accountRepository;
    private final LedgerTransactionRepository transactionRepository;

    public TransferService(AccountRepository accountRepository, LedgerTransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public LedgerTransaction transfer(UUID fromAccountId, UUID toAccountId, Money amount) {
        Objects.requireNonNull(fromAccountId, "fromAccountId must not be null");
        Objects.requireNonNull(toAccountId, "toAccountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        if (fromAccountId.equals(toAccountId)) {
            throw new DomainException("Source and destination accounts must be different");
        }
        if (Account.SYSTEM_ACCOUNT_ID.equals(fromAccountId) || Account.SYSTEM_ACCOUNT_ID.equals(toAccountId)) {
            throw new DomainException("Transfers involving system account are not allowed");
        }

        // Trava pessimista sempre na mesma ordem (pelo UUID) para evitar lost update e deadlock entre A->B e B->A.
        UUID firstId = fromAccountId.compareTo(toAccountId) < 0 ? fromAccountId : toAccountId;
        UUID secondId = firstId.equals(fromAccountId) ? toAccountId : fromAccountId;

        Account first =
                accountRepository.findByIdForUpdate(firstId).orElseThrow(() -> new AccountNotFoundException(firstId));
        Account second =
                accountRepository.findByIdForUpdate(secondId).orElseThrow(() -> new AccountNotFoundException(secondId));

        Account from = first.id().equals(fromAccountId) ? first : second;
        Account to = first.id().equals(toAccountId) ? first : second;

        if (!from.isCustomer() || !to.isCustomer()) {
            throw new DomainException("Transfers are only allowed between customer accounts");
        }

        from.debit(amount);
        to.credit(amount);

        LedgerTransaction transaction = LedgerTransaction.transfer(
                from.id(), to.id(), amount, Instant.now().truncatedTo(ChronoUnit.MICROS));
        LedgerTransaction saved = transactionRepository.save(transaction);

        accountRepository.save(from);
        accountRepository.save(to);
        return saved;
    }

    @Transactional(readOnly = true)
    public LedgerTransaction getById(UUID id) {
        return transactionRepository
                .findById(id)
                .filter(tx -> tx.type() == TransactionType.TRANSFER)
                .orElseThrow(() -> new TransactionNotFoundException(id));
    }
}
