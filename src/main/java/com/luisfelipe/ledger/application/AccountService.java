package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional
    public Account create(String name) {
        Account account = Account.createCustomer(name, Instant.now().truncatedTo(ChronoUnit.MICROS));
        return accountRepository.save(account);
    }

    @Transactional(readOnly = true)
    public Account getById(UUID id) {
        return accountRepository.findById(id).orElseThrow(() -> new AccountNotFoundException(id));
    }
}
