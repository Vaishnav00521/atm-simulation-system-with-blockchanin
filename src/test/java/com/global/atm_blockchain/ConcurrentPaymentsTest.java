package com.global.atm_blockchain;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.exception.VelocityLimitExceededException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentType;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/** Many requests at the same instant. Runs on H2 here and on MySQL in the subclass. */
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentPaymentsTest extends LedgerTestSupport {

    private record Outcome(PaymentResult result, RuntimeException refusal) {}

    @Test
    void simultaneousWithdrawalsCannotOverdraw() throws Exception {
        User user = newUser("100", "0");

        List<Outcome> outcomes = atOnce(20, i ->
                pay(user, PaymentType.WITHDRAW, CurrencyCode.USD, "10", null, newKey()));

        assertEquals(10, succeeded(outcomes));
        outcomes.stream().filter(o -> o.refusal() != null)
                .forEach(o -> assertEquals("Insufficient USD balance.", o.refusal().getMessage()));
        assertBalance("0", user, CurrencyCode.USD);
        assertLedgerMatchesBalances();
    }

    @Test
    void simultaneousWithdrawalsCannotPassTheDailyLimit() throws Exception {
        User user = newUser("15000", "0");

        List<Outcome> outcomes = atOnce(12, i ->
                pay(user, PaymentType.WITHDRAW, CurrencyCode.USD, "1000", null, newKey()));

        assertEquals(5, succeeded(outcomes));
        outcomes.stream().filter(o -> o.refusal() != null)
                .forEach(o -> assertInstanceOf(VelocityLimitExceededException.class, o.refusal()));
        assertBalance("10000", user, CurrencyCode.USD);
        assertLedgerMatchesBalances();
    }

    @Test
    void simultaneousRetriesMoveMoneyOnce() throws Exception {
        User user = newUser("500", "0");
        String key = newKey();

        List<Outcome> outcomes = atOnce(10, i ->
                pay(user, PaymentType.WITHDRAW, CurrencyCode.USD, "50", null, key));

        assertEquals(10, succeeded(outcomes));
        assertEquals(1, outcomes.stream().map(o -> o.result().transaction().id()).distinct().count());
        assertEquals(9, outcomes.stream().filter(o -> o.result().replayed()).count());
        assertBalance("450", user, CurrencyCode.USD);
        assertLedgerMatchesBalances();
    }

    @Test
    void oppositeTransfersDoNotDeadlockOrLoseMoney() throws Exception {
        User first = newUser("1000", "0");
        User second = newUser("1000", "0");

        List<Outcome> outcomes = atOnce(40, i -> {
            User from = i % 2 == 0 ? first : second;
            User to = i % 2 == 0 ? second : first;
            return pay(from, PaymentType.TRANSFER, CurrencyCode.USD, "7", to.getUsername(), newKey());
        });

        assertEquals(40, succeeded(outcomes), () -> outcomes.stream()
                .filter(o -> o.refusal() != null).map(o -> o.refusal().toString()).findFirst().orElse(""));
        assertBalance("1000", first, CurrencyCode.USD);
        assertBalance("1000", second, CurrencyCode.USD);
        assertLedgerMatchesBalances();
    }

    private static long succeeded(List<Outcome> outcomes) {
        return outcomes.stream().filter(o -> o.result() != null).count();
    }

    /** Starts all calls together. A refusal is an outcome; any other error fails the test. */
    private static List<Outcome> atOnce(int count, IntFunction<PaymentResult> call) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(count);
        CyclicBarrier start = new CyclicBarrier(count);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(threads.submit(() -> {
                    start.await();
                    try {
                        return new Outcome(call.apply(index), null);
                    } catch (ApiException | VelocityLimitExceededException refusal) {
                        return new Outcome(null, refusal);
                    }
                }));
            }
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(60, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            threads.shutdownNow();
        }
    }
}
