package com.luisfelipe.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.luisfelipe.ledger.application.AccountService;
import com.luisfelipe.ledger.application.DepositService;
import com.luisfelipe.ledger.application.TransferService;
import com.luisfelipe.ledger.domain.Account;
import com.luisfelipe.ledger.domain.InsufficientBalanceException;
import com.luisfelipe.ledger.domain.Money;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class TransferConcurrencyIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(TransferConcurrencyIntegrationTest.class);

    @Autowired
    private AccountService accountService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void fiftyConcurrentTransfersOfTenFromHundredBalanceShouldSucceedExactlyTenTimes() throws Exception {
        Account from = accountService.create("Concurrency Source");
        Account to = accountService.create("Concurrency Target");
        depositService.deposit(from.id(), Money.of("100.00"), null);

        int totalRequests = 50;
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger insufficientBalanceFailures = new AtomicInteger();
        AtomicInteger otherFailures = new AtomicInteger();

        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(totalRequests)) {
            for (int i = 0; i < totalRequests; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        transferService.transfer(from.id(), to.id(), Money.of("10.00"));
                        successes.incrementAndGet();
                    } catch (InsufficientBalanceException ex) {
                        insufficientBalanceFailures.incrementAndGet();
                    } catch (Exception ex) {
                        otherFailures.incrementAndGet();
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }

        BigDecimal fromBalance = accountService.getById(from.id()).balance();
        BigDecimal toBalance = accountService.getById(to.id()).balance();
        BigDecimal fromEntriesSum = sumEntries(from.id());
        BigDecimal toEntriesSum = sumEntries(to.id());

        log.info(
                "50 concurrent transfers result: successes={}, insufficientBalance={}, otherErrors={}, "
                        + "fromBalance={}, fromEntriesSum={}, toBalance={}, toEntriesSum={}",
                successes.get(),
                insufficientBalanceFailures.get(),
                otherFailures.get(),
                fromBalance,
                fromEntriesSum,
                toBalance,
                toEntriesSum);

        assertThat(successes.get()).isEqualTo(10);
        assertThat(insufficientBalanceFailures.get()).isEqualTo(40);
        assertThat(otherFailures.get()).isEqualTo(0);
        assertThat(fromBalance).isEqualByComparingTo("0.00");
        assertThat(toBalance).isEqualByComparingTo("100.00");
        assertThat(fromBalance).isEqualByComparingTo(fromEntriesSum);
        assertThat(toBalance).isEqualByComparingTo(toEntriesSum);
    }

    @Test
    void concurrentOppositeTransfersBetweenSameAccountsDoNotDeadlock() throws Exception {
        Account accountA = accountService.create("Deadlock Account A");
        Account accountB = accountService.create("Deadlock Account B");
        depositService.deposit(accountA.id(), Money.of("500.00"), null);
        depositService.deposit(accountB.id(), Money.of("500.00"), null);

        int transfersPerDirection = 20;
        int totalRequests = transfersPerDirection * 2;
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();

        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(totalRequests)) {
            for (int i = 0; i < transfersPerDirection; i++) {
                futures.add(pool.submit(
                        () -> runTransfer(accountA.id(), accountB.id(), ready, start, successes, failures)));
                futures.add(pool.submit(
                        () -> runTransfer(accountB.id(), accountA.id(), ready, start, successes, failures)));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }

        BigDecimal balanceA = accountService.getById(accountA.id()).balance();
        BigDecimal balanceB = accountService.getById(accountB.id()).balance();
        BigDecimal sumA = sumEntries(accountA.id());
        BigDecimal sumB = sumEntries(accountB.id());

        assertThat(successes.get()).isEqualTo(totalRequests);
        assertThat(failures.get()).isEqualTo(0);
        assertThat(balanceA).isEqualByComparingTo("500.00");
        assertThat(balanceB).isEqualByComparingTo("500.00");
        assertThat(balanceA).isEqualByComparingTo(sumA);
        assertThat(balanceB).isEqualByComparingTo(sumB);
    }

    private void runTransfer(
            UUID fromId,
            UUID toId,
            CountDownLatch ready,
            CountDownLatch start,
            AtomicInteger successes,
            AtomicInteger failures) {
        ready.countDown();
        try {
            start.await();
            transferService.transfer(fromId, toId, Money.of("10.00"));
            successes.incrementAndGet();
        } catch (Exception ex) {
            log.error("Unexpected error in opposite transfer test", ex);
            failures.incrementAndGet();
        }
    }

    private BigDecimal sumEntries(UUID accountId) {
        BigDecimal sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM entries WHERE account_id = ?", BigDecimal.class, accountId);
        return sum != null ? sum : BigDecimal.ZERO;
    }
}
