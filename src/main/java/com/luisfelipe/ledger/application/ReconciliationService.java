package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.AccountNotFoundException;
import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.InsufficientBalanceException;
import com.luisfelipe.ledger.domain.LedgerTransaction;
import com.luisfelipe.ledger.domain.Money;
import com.luisfelipe.ledger.domain.OriginalPaymentNotFoundException;
import com.luisfelipe.ledger.domain.PixCharge;
import com.luisfelipe.ledger.domain.ReconciliationConflictException;
import com.luisfelipe.ledger.domain.ReconciliationNotFoundException;
import com.luisfelipe.ledger.domain.ReconciliationStatus;
import com.luisfelipe.ledger.domain.RefundLimitExceededException;
import com.luisfelipe.ledger.domain.ResolutionStatus;
import com.luisfelipe.ledger.domain.StatementImport;
import com.luisfelipe.ledger.domain.StatementLine;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationService {

    private final StatementParser statementParser;
    private final ReconciliationRepository reconciliationRepository;
    private final LedgerTransactionRepository ledgerTransactionRepository;
    private final PixChargeRepository pixChargeRepository;
    private final AccountRepository accountRepository;
    private final DepositService depositService;
    private final RefundService refundService;

    public ReconciliationService(
            StatementParser statementParser,
            ReconciliationRepository reconciliationRepository,
            LedgerTransactionRepository ledgerTransactionRepository,
            PixChargeRepository pixChargeRepository,
            AccountRepository accountRepository,
            DepositService depositService,
            RefundService refundService) {
        this.statementParser = statementParser;
        this.reconciliationRepository = reconciliationRepository;
        this.ledgerTransactionRepository = ledgerTransactionRepository;
        this.pixChargeRepository = pixChargeRepository;
        this.accountRepository = accountRepository;
        this.depositService = depositService;
        this.refundService = refundService;
    }

    @Transactional
    public StatementImport reconcile(byte[] csvBytes, Instant from, Instant to) {
        if (csvBytes == null || csvBytes.length == 0) {
            throw new DomainException("Statement CSV must not be empty");
        }
        if (from == null || to == null || from.isAfter(to)) {
            throw new DomainException("Invalid reconciliation period: 'from' must be before or equal to 'to'");
        }

        List<ParsedStatementRow> rows = statementParser.parse(csvBytes);
        String fileHash = sha256Hex(csvBytes);
        UUID importId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        StatementImport header = new StatementImport(importId, fileHash, from, to, now, List.of());
        reconciliationRepository.insertImport(header);

        List<ExternalLedgerEntry> periodEntries = ledgerTransactionRepository.findExternalTransactionsBetween(from, to);
        Map<String, ExternalLedgerEntry> periodMap = new HashMap<>();
        for (ExternalLedgerEntry entry : periodEntries) {
            periodMap.put(entry.externalId(), entry);
        }

        Set<String> seenInCsv = new HashSet<>();
        Set<String> matchedExternalIds = new HashSet<>();
        List<StatementLine> lines = new ArrayList<>();

        for (ParsedStatementRow row : rows) {
            if (!seenInCsv.add(row.externalId())) {
                lines.add(new StatementLine(
                        UUID.randomUUID(),
                        importId,
                        row.externalId(),
                        row.endToEndId(),
                        row.txid(),
                        row.amount(),
                        null,
                        row.occurredAt(),
                        ReconciliationStatus.DUPLICATED,
                        ResolutionStatus.IGNORED,
                        null,
                        null));
                continue;
            }

            ExternalLedgerEntry ledger = periodMap.get(row.externalId());
            if (ledger == null) {
                ledger = ledgerTransactionRepository
                        .findExternalTransactionByExternalId(row.externalId())
                        .orElse(null);
            }

            if (ledger != null) {
                matchedExternalIds.add(row.externalId());
                if (ledger.signedCustomerAmount().compareTo(row.amount()) == 0) {
                    lines.add(new StatementLine(
                            UUID.randomUUID(),
                            importId,
                            row.externalId(),
                            row.endToEndId(),
                            row.txid(),
                            row.amount(),
                            ledger.signedCustomerAmount(),
                            row.occurredAt(),
                            ReconciliationStatus.MATCHED,
                            ResolutionStatus.NONE,
                            null,
                            null));
                } else {
                    lines.add(new StatementLine(
                            UUID.randomUUID(),
                            importId,
                            row.externalId(),
                            row.endToEndId(),
                            row.txid(),
                            row.amount(),
                            ledger.signedCustomerAmount(),
                            row.occurredAt(),
                            ReconciliationStatus.AMOUNT_MISMATCH,
                            ResolutionStatus.NEEDS_REVIEW,
                            null,
                            null));
                }
            } else {
                lines.add(handleMissingInLedger(importId, row));
            }
        }

        for (ExternalLedgerEntry ledger : periodEntries) {
            if (!matchedExternalIds.contains(ledger.externalId())) {
                lines.add(new StatementLine(
                        UUID.randomUUID(),
                        importId,
                        ledger.externalId(),
                        null,
                        null,
                        null,
                        ledger.signedCustomerAmount(),
                        ledger.createdAt(),
                        ReconciliationStatus.MISSING_IN_STATEMENT,
                        ResolutionStatus.NEEDS_REVIEW,
                        null,
                        null));
            }
        }

        reconciliationRepository.saveLines(lines);
        return new StatementImport(importId, fileHash, from, to, now, lines);
    }

    @Transactional(readOnly = true)
    public StatementImport getById(UUID id) {
        return reconciliationRepository.findImportById(id).orElseThrow(() -> new ReconciliationNotFoundException(id));
    }

    @Transactional
    public StatementLine adjustMismatch(UUID reconciliationId, UUID itemId, String justification) {
        if (justification == null || justification.isBlank()) {
            throw new DomainException("Justification must not be blank");
        }
        String trimmedJustification = justification.trim();

        StatementLine line = reconciliationRepository
                .findLineForUpdate(reconciliationId, itemId)
                .orElseThrow(() -> new ReconciliationNotFoundException(itemId));

        if (line.status() != ReconciliationStatus.AMOUNT_MISMATCH) {
            throw new ReconciliationConflictException("Only AMOUNT_MISMATCH items can be adjusted");
        }
        if (line.resolutionStatus() != ResolutionStatus.NEEDS_REVIEW) {
            throw new ReconciliationConflictException("Reconciliation item is already resolved");
        }

        ExternalLedgerEntry ledger = ledgerTransactionRepository
                .findExternalTransactionByExternalId(line.externalId())
                .orElseThrow(() -> new ReconciliationConflictException(
                        "Original ledger transaction not found for externalId: " + line.externalId()));

        Account account = accountRepository
                .findByIdForUpdate(ledger.customerAccountId())
                .orElseThrow(() -> new AccountNotFoundException(ledger.customerAccountId()));

        BigDecimal diff = line.statementAmount().subtract(line.ledgerAmount());
        if (diff.signum() > 0) {
            account.credit(Money.of(diff));
        } else {
            account.debit(Money.of(diff.abs()));
        }

        LedgerTransaction adjustmentTx =
                LedgerTransaction.adjustment(account.id(), diff, Instant.now().truncatedTo(ChronoUnit.MICROS));
        LedgerTransaction savedTx = ledgerTransactionRepository.save(adjustmentTx);
        accountRepository.save(account);

        boolean updated =
                reconciliationRepository.markAdjustedIfNeedsReview(itemId, savedTx.id(), trimmedJustification);
        if (!updated) {
            throw new ReconciliationConflictException("Reconciliation item was already resolved concurrently");
        }

        return new StatementLine(
                line.id(),
                line.importId(),
                line.externalId(),
                line.endToEndId(),
                line.txid(),
                line.statementAmount(),
                line.ledgerAmount(),
                line.occurredAt(),
                line.status(),
                ResolutionStatus.ADJUSTED,
                savedTx.id(),
                trimmedJustification);
    }

    private StatementLine handleMissingInLedger(UUID importId, ParsedStatementRow row) {
        if (row.amount().signum() > 0 && row.txid() != null && !row.txid().isBlank()) {
            Optional<PixCharge> chargeOpt = pixChargeRepository.findByTxid(row.txid());
            if (chargeOpt.isPresent()) {
                PixCharge charge = chargeOpt.get();
                LedgerTransaction depositTx =
                        depositService.deposit(charge.accountId(), Money.of(row.amount()), row.externalId());
                return new StatementLine(
                        UUID.randomUUID(),
                        importId,
                        row.externalId(),
                        row.endToEndId(),
                        row.txid(),
                        row.amount(),
                        row.amount(),
                        row.occurredAt(),
                        ReconciliationStatus.MISSING_IN_LEDGER,
                        ResolutionStatus.AUTO_RESOLVED,
                        depositTx.id(),
                        null);
            }
        }
        if (row.amount().signum() < 0
                && row.endToEndId() != null
                && !row.endToEndId().isBlank()) {
            try {
                LedgerTransaction refundTx = refundService.refund(
                        row.endToEndId(), Money.of(row.amount().abs()), row.externalId());
                return new StatementLine(
                        UUID.randomUUID(),
                        importId,
                        row.externalId(),
                        row.endToEndId(),
                        row.txid(),
                        row.amount(),
                        row.amount(),
                        row.occurredAt(),
                        ReconciliationStatus.MISSING_IN_LEDGER,
                        ResolutionStatus.AUTO_RESOLVED,
                        refundTx.id(),
                        null);
            } catch (OriginalPaymentNotFoundException
                    | InsufficientBalanceException
                    | RefundLimitExceededException ex) {
                return new StatementLine(
                        UUID.randomUUID(),
                        importId,
                        row.externalId(),
                        row.endToEndId(),
                        row.txid(),
                        row.amount(),
                        null,
                        row.occurredAt(),
                        ReconciliationStatus.MISSING_IN_LEDGER,
                        ResolutionStatus.NEEDS_REVIEW,
                        null,
                        ex.getMessage());
            }
        }
        return new StatementLine(
                UUID.randomUUID(),
                importId,
                row.externalId(),
                row.endToEndId(),
                row.txid(),
                row.amount(),
                null,
                row.occurredAt(),
                ReconciliationStatus.MISSING_IN_LEDGER,
                ResolutionStatus.NEEDS_REVIEW,
                null,
                null);
    }

    private String sha256Hex(byte[] input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
