package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.PixCharge;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChargeService {

    private final AccountRepository accountRepository;
    private final PixChargeRepository chargeRepository;

    public ChargeService(AccountRepository accountRepository, PixChargeRepository chargeRepository) {
        this.accountRepository = accountRepository;
        this.chargeRepository = chargeRepository;
    }

    @Transactional
    public PixCharge create(UUID accountId, Money amount) {
        Objects.requireNonNull(accountId, "accountId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        if (Account.SYSTEM_ACCOUNT_ID.equals(accountId)) {
            throw new DomainException("Cannot create charge for system account");
        }
        Account account =
                accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));
        if (!account.isCustomer()) {
            throw new DomainException("Charges are only allowed for customer accounts");
        }
        PixCharge charge = PixCharge.create(account.id(), amount, Instant.now().truncatedTo(ChronoUnit.MICROS));
        return chargeRepository.save(charge);
    }
}
