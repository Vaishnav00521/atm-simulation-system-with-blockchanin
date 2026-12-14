package com.global.atm_blockchain;

import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.exception.VelocityLimitExceededException;
import com.global.atm_blockchain.ledger.LedgerVerifier;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/** Many requests at the same instant, against PostgreSQL. */
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentPaymentsTest extends LedgerTestSupport {

    private record Outcome(PaymentResult result, RuntimeException refusal) {}

    @Autowired private LedgerVerifier verifier;

    @Test
    void aHundredSimultaneousWithdrawalsCannotOverdraw() throws Exception {
        User user = newUser("1000");

        List<Outcome> outcomes = atOnce(100, i -> pay(user, PaymentType.WITHDRAW, "100", null, newKey()));

        assertEquals(10, succeeded(outcomes));
        outcomes.stream().filter(o -> o.refusal() != null)
                .forEach(o -> assertEquals("Insufficient INR balance.", o.refusal().getMessage()));
        assertBalance("0", user);
        assertLedgerMatchesBalances();
        assertEquals(List.of(), verifier.verify().problems());
    }

    @Test
    void simultaneousWithdrawalsCannotPassTheDailyLimit() throws Exception {
        User user = newUser("150000");

        List<Outcome> outcomes = atOnce(12, i -> pay(user, PaymentType.WITHDRAW, "10000", null, newKey()));

        assertEquals(5, succeeded(outcomes));
        outcomes.stream().filter(o -> o.refusal() != null)
                .forEach(o -> assertInstanceOf(VelocityLimitExceededException.class, o.refusal()));
        assertBalance("100000", user);
        assertLedgerMatchesBalances();
    }

    @Test
    void simultaneousRetriesMoveMoneyOnce() throws Exception {
        User user = newUser("500");
        String key = newKey();

        List<Outcome> outcomes = atOnce(100, i -> pay(user, PaymentType.WITHDRAW, "50", null, key));

        assertEquals(100, succeeded(outcomes));
        assertEquals(1, outcomes.stream().map(o -> o.result().transaction().id()).distinct().count());
        assertEquals(99, outcomes.stream().filter(o -> o.result().replayed()).count());
        assertBalance("450", user);
        assertLedgerMatchesBalances();
    }

    @Test
    void oppositeTransfersDoNotDeadlockOrLoseMoney() throws Exception {
        User first = newUser("1000");
        User second = newUser("1000");

        List<Outcome> outcomes = atOnce(40, i -> {
            User from = i % 2 == 0 ? first : second;
            User to = i % 2 == 0 ? second : first;
            return pay(from, PaymentType.TRANSFER, "7", to.getUsername(), newKey());
        });

        assertEquals(40, succeeded(outcomes), () -> outcomes.stream()
                .filter(o -> o.refusal() != null).map(o -> o.refusal().toString()).findFirst().orElse(""));
        assertBalance("1000", first);
        assertBalance("1000", second);
        assertLedgerMatchesBalances();
        assertEquals(List.of(), verifier.verify().problems());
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
