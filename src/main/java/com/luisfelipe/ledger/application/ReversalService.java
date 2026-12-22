package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.Entry;
import com.luisfelipe.ledger.domain.InvalidReversalException;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.TransactionNotFoundException;
import com.luisfelipe.ledger.domain.TransactionType;
import com.luisfelipe.ledger.domain.TransferAlreadyReversedException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReversalService {

    private final AccountRepository accountRepository;
    private final LedgerTransactionRepository transactionRepository;

    public ReversalService(AccountRepository accountRepository, LedgerTransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public LedgerTransaction reverseTransfer(UUID transferId) {
        Objects.requireNonNull(transferId, "transferId must not be null");
        LedgerTransaction original = transactionRepository
                .findById(transferId)
                .orElseThrow(() -> new TransactionNotFoundException(transferId));

        if (original.type() != TransactionType.TRANSFER) {
            throw new InvalidReversalException("Only TRANSFER transactions can be reversed");
        }

        Entry originalDebit = original.entries().stream()
                .filter(e -> e.amount().signum() < 0)
                .findFirst()
                .orElseThrow(() -> new InvalidReversalException("Original transfer has no debit entry"));
        Entry originalCredit = original.entries().stream()
                .filter(e -> e.amount().signum() > 0)
                .findFirst()
                .orElseThrow(() -> new InvalidReversalException("Original transfer has no credit entry"));

        UUID originalFromId = originalDebit.accountId();
        UUID originalToId = originalCredit.accountId();
        Money amount = Money.of(originalCredit.amount());

        UUID firstId = originalFromId.compareTo(originalToId) < 0 ? originalFromId : originalToId;
        UUID secondId = firstId.equals(originalFromId) ? originalToId : originalFromId;

        Account first =
                accountRepository.findByIdForUpdate(firstId).orElseThrow(() -> new AccountNotFoundException(firstId));
        Account second =
                accountRepository.findByIdForUpdate(secondId).orElseThrow(() -> new AccountNotFoundException(secondId));

        Account originalFrom = first.id().equals(originalFromId) ? first : second;
        Account originalTo = first.id().equals(originalToId) ? first : second;

        if (transactionRepository.existsReversalFor(original.id())) {
            throw new TransferAlreadyReversedException(original.id());
        }

        // Estorno debita quem recebeu e credita quem enviou originalmente.
        originalTo.debit(amount);
        originalFrom.credit(amount);

        LedgerTransaction reversalTx = LedgerTransaction.reversal(
                original.id(),
                originalFrom.id(),
                originalTo.id(),
                amount,
                Instant.now().truncatedTo(ChronoUnit.MICROS));
        LedgerTransaction saved = transactionRepository.save(reversalTx);

        accountRepository.save(originalFrom);
        accountRepository.save(originalTo);
        return saved;
    }
}
