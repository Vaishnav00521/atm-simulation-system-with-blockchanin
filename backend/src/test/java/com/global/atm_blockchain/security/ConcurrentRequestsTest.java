package com.global.atm_blockchain.security;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.ledger.LedgerVerifier;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Many requests at the same instant through the API, with sessions and approvals in the way.
 * ConcurrentPaymentsTest does the same to the payment service alone.
 */
class ConcurrentRequestsTest extends ApiTestSupport {

    private static final int AT_ONCE = 100;

    @Autowired private LedgerVerifier verifier;

    @Test
    void aHundredApprovedWithdrawalsAtOnceCannotOverdraw() throws Exception {
        User user = newUser("1000");

        // Each with an approval and a key of its own, so only the balance can stop it
        List<MockHttpServletResponse> answers = atOnce(() -> payment(user, "withdraw", newKey(), money("100")));

        assertEquals(10, withStatus(200, answers));
        assertEquals(90, withStatus(422, answers));
        assertBalance("0", user);
        assertLedgerMatchesBalances();
        assertEquals(List.of(), verifier.verify().problems());
    }

    @Test
    void aHundredCopiesOfOneRequestChargeOnce() throws Exception {
        User user = newUser("1000");
        String key = newKey();
        String approval = approvals.grant(user,
                        approvals.terms("WITHDRAW", new BigDecimal("100"), null, null), Approvals.Method.TOTP, "test")
                .approvalId().toString();

        List<MockHttpServletResponse> answers = atOnce(() -> send(user, post("/api/payments/withdraw")
                .header("Idempotency-Key", key)
                .header("X-Approval", approval)
                .content(money("100"))));

        assertEquals(AT_ONCE, withStatus(200, answers), "a copy is answered, not refused for its spent approval");
        assertEquals(1, answers.stream().filter(a -> "false".equals(a.getHeader("Idempotent-Replayed"))).count());
        List<String> bodies = new ArrayList<>();
        for (MockHttpServletResponse answer : answers) {
            bodies.add(answer.getContentAsString());
        }
        assertEquals(1, bodies.stream().distinct().count(), "every copy gets the first result");
        assertBalance("900", user);
        assertEquals(2, history(user, "").path("totalElements").asInt(), "the opening and one withdrawal");
        assertLedgerMatchesBalances();
    }

    private static long withStatus(int status, List<MockHttpServletResponse> answers) {
        return answers.stream().filter(answer -> answer.getStatus() == status).count();
    }

    /** Starts every request together. */
    private static <T> List<T> atOnce(Callable<T> request) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(AT_ONCE);
        CyclicBarrier start = new CyclicBarrier(AT_ONCE);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < AT_ONCE; i++) {
                futures.add(threads.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            List<T> answers = new ArrayList<>();
            for (Future<T> future : futures) {
                answers.add(future.get(90, TimeUnit.SECONDS));
            }
            return answers;
        } finally {
            threads.shutdownNow();
        }
    }
}
