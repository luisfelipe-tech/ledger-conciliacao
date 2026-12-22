package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.PixChargeRepository;
import com.luisfelipe.ledger.domain.PixCharge;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class JpaPixChargeRepository implements PixChargeRepository {

    private final SpringDataPixChargeRepository delegate;

    public JpaPixChargeRepository(SpringDataPixChargeRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public PixCharge save(PixCharge charge) {
        return delegate.saveAndFlush(PixChargeJpaEntity.fromDomain(charge)).toDomain();
    }

    @Override
    public Optional<PixCharge> findByTxid(String txid) {
        return delegate.findById(txid).map(PixChargeJpaEntity::toDomain);
    }
}
