package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository {

    Account save(Account account);

    Optional<Account> findById(UUID id);

    Optional<Account> findByIdForUpdate(UUID id);
}
