package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.InsufficientBalanceException;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.OriginalPaymentNotFoundException;
import com.luisfelipe.ledger.domain.RefundLimitExceededException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefundService {

    private final AccountRepository accountRepository;
    private final LedgerTransactionRepository transactionRepository;

    public RefundService(AccountRepository accountRepository, LedgerTransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional(
            noRollbackFor = {
                OriginalPaymentNotFoundException.class,
                InsufficientBalanceException.class,
                RefundLimitExceededException.class
            })
    public LedgerTransaction refund(String endToEndId, Money amount, String refundId) {
        Objects.requireNonNull(endToEndId, "endToEndId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(refundId, "refundId must not be null");

        ExternalLedgerEntry deposit = transactionRepository
                .findExternalTransactionByExternalId(endToEndId)
                .filter(entry -> entry.signedCustomerAmount().signum() > 0)
                .orElseThrow(() -> new OriginalPaymentNotFoundException(endToEndId));

        // Trava apenas a conta do cliente: serializa devoluções parciais concorrentes e valida saldo sem travar
        // external-world.
        Account customer = accountRepository
                .findByIdForUpdate(deposit.customerAccountId())
                .orElseThrow(() -> new AccountNotFoundException(deposit.customerAccountId()));

        BigDecimal alreadyRefunded = transactionRepository.sumRefundedAmount(deposit.transactionId());
        BigDecimal attemptedTotal = alreadyRefunded.add(amount.amount());
        if (attemptedTotal.compareTo(deposit.signedCustomerAmount()) > 0) {
            throw new RefundLimitExceededException(endToEndId, deposit.signedCustomerAmount(), attemptedTotal);
        }

        customer.debit(amount);

        LedgerTransaction refundTx = LedgerTransaction.refund(
                deposit.transactionId(),
                customer.id(),
                amount,
                refundId,
                Instant.now().truncatedTo(ChronoUnit.MICROS));
        LedgerTransaction saved = transactionRepository.save(refundTx);
        accountRepository.save(customer);
        return saved;
    }
}
