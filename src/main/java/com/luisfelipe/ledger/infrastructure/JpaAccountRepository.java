package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.AccountRepository;
import com.luisfelipe.ledger.domain.Account;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class JpaAccountRepository implements AccountRepository {

    private final SpringDataAccountRepository delegate;

    public JpaAccountRepository(SpringDataAccountRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public Account save(Account account) {
        AccountJpaEntity saved = delegate.saveAndFlush(AccountJpaEntity.fromDomain(account));
        return saved.toDomain();
    }

    @Override
    public Optional<Account> findById(UUID id) {
        return delegate.findById(id).map(AccountJpaEntity::toDomain);
    }

    @Override
    public Optional<Account> findByIdForUpdate(UUID id) {
        return delegate.findByIdForUpdate(id).map(AccountJpaEntity::toDomain);
    }
}
