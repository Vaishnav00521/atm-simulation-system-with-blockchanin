package com.global.atm_blockchain.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.payment.VelocityLimitExceededException;
import com.global.atm_blockchain.schedule.ScheduledTransactionService;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Freezing payments and choosing lower limits: both make an account safer at once; undoing them is harder. */
class AccountControlsTest extends ApiTestSupport {

    @Autowired private ScheduledTransactionService schedules;

    private static void assertStatus(int expected, MockHttpServletResponse response) throws Exception {
        assertEquals(expected, response.getStatus(), response.getContentAsString());
    }

    /** Someone who has an authenticator app, so being asked to approve is possible. */
    private User withSecondFactor(User user) {
        jdbc.update("update users set totp_enabled = true where id = ?", user.getId());
        return user;
    }

    private String securityApproval(User user) {
        return approvals.grant(user, Approvals.Terms.SECURITY_CHANGE, Approvals.Method.TOTP, "test")
                .approvalId().toString();
    }

    private MockHttpServletResponse freeze(User user) throws Exception {
        return send(user, post("/api/account/freeze"));
    }

    private MockHttpServletResponse unfreeze(User user, String approval) throws Exception {
        var request = post("/api/account/unfreeze");
        if (approval != null) {
            request.header("X-Approval", approval);
        }
        return send(user, request);
    }

    private MockHttpServletResponse setLimits(User user, Map<String, Object> body, String approval) throws Exception {
        var request = put("/api/limits/own").content(json.writeValueAsString(body));
        if (approval != null) {
            request.header("X-Approval", approval);
        }
        return send(user, request);
    }

    private int audited(User user, String action) {
        return jdbc.queryForObject("select count(*) from audit_log where username = ? and action = ?",
                Integer.class, user.getUsername(), action);
    }

    private JsonNode limits(User user) throws Exception {
        return body(send(user, get("/api/limits")));
    }

    // ---- freezing ----

    @Test
    void aFrozenAccountRefusesWithdrawalsAndTransfersAndMovesNothing() throws Exception {
        User user = newUser("1000");
        User friend = newUser("1000");
        assertStatus(200, freeze(user));

        MockHttpServletResponse withdrawal = payment(user, "withdraw", newKey(), money("10"));
        assertStatus(423, withdrawal);
        assertEquals("PAYMENTS_FROZEN", body(withdrawal).path("code").asText());
        assertStatus(423, payment(user, "transfer", newKey(), transferTo(friend, "10")));

        assertBalance("1000", user);
        assertBalance("1000", friend);
        assertEquals(1, jdbc.queryForObject("select count(*) from transactions where payer_id = ? or payee_id = ?",
                Integer.class, user.getId(), user.getId()), "only the opening balance");
        assertLedgerMatchesBalances();
        // The refusal is on record
        assertEquals(1, audited(user, "WITHDRAW_FAILED"));
    }

    @Test
    void moneyStillArrivesInAFrozenAccount() throws Exception {
        User user = newUser("1000");
        User sender = newUser("1000");
        assertStatus(200, freeze(user));

        assertStatus(200, payment(sender, "transfer", newKey(), transferTo(user, "40")));
        assertStatus(200, payment(user, "deposit", newKey(), money("5")));

        assertBalance("1045", user);
        assertLedgerMatchesBalances();
    }

    @Test
    void freezingTwiceIsHarmlessAndAnotherPersonIsNotAffected() throws Exception {
        User user = newUser("1000");
        User other = newUser("1000");

        assertStatus(200, freeze(user));
        assertStatus(200, freeze(user));

        assertEquals(1, audited(user, "PAYMENTS_FROZEN"));
        assertTrue(body(send(user, get("/api/account/controls"))).path("frozen").asBoolean());
        assertFalse(body(send(other, get("/api/account/controls"))).path("frozen").asBoolean());
        assertStatus(200, payment(other, "withdraw", newKey(), money("10")));
    }

    @Test
    void unfreezingNeedsAnApprovalThatIsNotSpentWhenItIsRefused() throws Exception {
        User user = withSecondFactor(newUser("1000"));
        assertStatus(200, freeze(user));

        MockHttpServletResponse without = unfreeze(user, null);
        assertStatus(403, without);
        assertEquals("APPROVAL_REQUIRED", body(without).path("code").asText());
        // An approval for a payment is not one for unfreezing
        String forPayment = approvals.grant(user,
                Approvals.Terms.payment(Approvals.Action.WITHDRAW, new java.math.BigDecimal("10"), null, null),
                Approvals.Method.TOTP, "test").approvalId().toString();
        assertEquals("APPROVAL_INVALID", body(unfreeze(user, forPayment)).path("code").asText());
        assertStatus(423, payment(user, "withdraw", newKey(), money("10")));

        String approval = securityApproval(user);
        assertStatus(200, unfreeze(user, approval));
        assertFalse(body(send(user, get("/api/account/controls"))).path("frozen").asBoolean());
        assertStatus(200, payment(user, "withdraw", newKey(), money("10")));
        assertEquals(1, audited(user, "PAYMENTS_UNFROZEN"));

        // Spent: it cannot undo a second freeze
        assertStatus(200, freeze(user));
        assertEquals("APPROVAL_INVALID", body(unfreeze(user, approval)).path("code").asText());
    }

    @Test
    void withoutASecondFactorTheAccountCannotBeUnfrozenUntilOneIsAdded() throws Exception {
        User user = newUser("1000");
        assertStatus(200, freeze(user));

        MockHttpServletResponse refused = unfreeze(user, null);

        assertStatus(403, refused);
        assertEquals("APPROVAL_SETUP_REQUIRED", body(refused).path("code").asText());
        assertTrue(body(send(user, get("/api/account/controls"))).path("frozen").asBoolean());
    }

    @Test
    void anotherPersonsApprovalDoesNotUnfreeze() throws Exception {
        User user = newUser("1000");
        User other = newUser("1000");
        assertStatus(200, freeze(user));

        assertEquals("APPROVAL_INVALID", body(unfreeze(user, securityApproval(other))).path("code").asText());
        assertTrue(body(send(user, get("/api/account/controls"))).path("frozen").asBoolean());
    }

    @Test
    void theFreezeRequestsNameNoone() throws Exception {
        User user = newUser("1000");
        User other = newUser("1000");

        // A user in the body or the query is ignored: the token decides who is frozen
        assertStatus(200, send(user, post("/api/account/freeze?username=" + other.getUsername())
                .content("{\"username\":\"" + other.getUsername() + "\"}")));

        assertTrue(body(send(user, get("/api/account/controls"))).path("frozen").asBoolean());
        assertFalse(body(send(other, get("/api/account/controls"))).path("frozen").asBoolean());
        assertEquals(401, mvc.perform(post("/api/account/freeze")).andReturn().getResponse().getStatus());
    }

    @Test
    void aStandingOrderIsSkippedWhileFrozenAndRunsAgainAfter() throws Exception {
        User user = newUser("1000");
        assertStatus(200, schedule(user,
                "{\"type\":\"WITHDRAW\",\"amount\":30,\"cronExpression\":\"0 0 12 * * *\"}"));
        assertStatus(200, freeze(user));

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));

        assertBalance("1000", user);
        assertEquals(Boolean.TRUE, jdbc.queryForObject("""
                select s.active from scheduled_transactions s where s.user_id = ?""", Boolean.class, user.getId()));
        assertStatus(200, unfreeze(user, securityApproval(user)));

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(4));
        assertBalance("970", user);
    }

    // ---- own limits ----

    @Test
    void aLowerLimitAppliesAtOnceAndNeedsNoApproval() throws Exception {
        User user = newUser("100000");

        assertStatus(200, setLimits(user, Map.of("daily", 1000), null));

        JsonNode now = limits(user);
        assertAmount("1000", now.path("dailyLimit"));
        assertAmount("1000", now.path("ownDaily"));
        assertAmount("50000", now.path("bankDaily"));
        assertAmount("200000", now.path("weeklyLimit"));
        assertStatus(200, payment(user, "withdraw", newKey(), money("600")));
        MockHttpServletResponse over = payment(user, "withdraw", newKey(), money("401"));
        assertStatus(429, over);
        assertEquals("VELOCITY_LIMIT_EXCEEDED", body(over).path("code").asText());
        assertAmount("1000", body(over).path("dailyLimit"));
        assertStatus(200, payment(user, "withdraw", newKey(), money("400")));
    }

    @Test
    void aLowerWeeklyLimitIsEnforcedToo() throws Exception {
        User user = newUser("100000");
        assertStatus(200, setLimits(user, Map.of("weekly", 1500), null));

        assertStatus(200, payment(user, "withdraw", newKey(), money("1000")));
        MockHttpServletResponse over = payment(user, "withdraw", newKey(), money("501"));
        assertStatus(429, over);
        assertTrue(body(over).path("message").asText().startsWith("Weekly INR limit exceeded"));
    }

    @Test
    void raisingALimitNeedsAnApprovalAndWaitsADay() throws Exception {
        User user = withSecondFactor(newUser("100000"));
        assertStatus(200, setLimits(user, Map.of("daily", 1000), null));

        MockHttpServletResponse without = setLimits(user, Map.of("daily", 5000), null);
        assertStatus(403, without);
        assertEquals("APPROVAL_REQUIRED", body(without).path("code").asText());
        assertAmount("1000", limits(user).path("dailyLimit"));

        assertStatus(200, setLimits(user, Map.of("daily", 5000), securityApproval(user)));
        JsonNode waiting = limits(user);
        assertAmount("1000", waiting.path("dailyLimit"));
        assertAmount("5000", waiting.path("pendingDaily"));
        assertFalse(waiting.path("pendingAt").isNull());
        // The person is told, so a raise they did not make is seen while it waits
        assertEquals(1, jdbc.queryForObject("select count(*) from notices where user_id = ? and kind = 'LIMIT_CHANGED'",
                Integer.class, user.getId()));
        assertStatus(429, payment(user, "withdraw", newKey(), money("1001")));

        // A day later: stands for waiting, by moving the moment it was due
        jdbc.update("update account_controls set limit_raise_at = now() - interval '1 second' where user_id = ?",
                user.getId());
        JsonNode after = limits(user);
        assertAmount("5000", after.path("dailyLimit"));
        assertAmount("5000", after.path("ownDaily"));
        assertTrue(after.path("pendingDaily").isNull());
        assertStatus(200, payment(user, "withdraw", newKey(), money("4000")));
    }

    @Test
    void theRaiseApprovalCannotBeUsedTwiceOrByAnotherPerson() throws Exception {
        User user = newUser("100000");
        User other = newUser("100000");
        assertStatus(200, setLimits(user, Map.of("daily", 1000), null));

        assertEquals("APPROVAL_INVALID",
                body(setLimits(user, Map.of("daily", 2000), securityApproval(other))).path("code").asText());
        String approval = securityApproval(user);
        assertStatus(200, setLimits(user, Map.of("daily", 2000), approval));
        assertEquals("APPROVAL_INVALID",
                body(setLimits(user, Map.of("daily", 3000), approval)).path("code").asText());
    }

    @Test
    void aLimitAboveTheBanksOrNotAnAmountIsRefused() throws Exception {
        User user = newUser("1000");

        assertStatus(400, setLimits(user, Map.of("daily", 50001), securityApproval(user)));
        assertStatus(400, setLimits(user, Map.of("weekly", 200001), securityApproval(user)));
        assertStatus(400, setLimits(user, Map.of("daily", 0), null));
        assertStatus(400, setLimits(user, Map.of("daily", -5), null));
        assertStatus(400, setLimits(user, Map.of("daily", 10.001), null));
        assertStatus(400, setLimits(user, Map.of(), null));

        assertTrue(limits(user).path("ownDaily").isNull());
        assertEquals(0, jdbc.queryForObject("select count(*) from audit_log where username = ? and action = ?",
                Integer.class, user.getUsername(), "LIMITS_CHANGED"));
    }

    @Test
    void loweringAgainClearsAWaitingRaiseAndLeavesAnotherOneAlone() throws Exception {
        User user = newUser("100000");
        assertStatus(200, setLimits(user, Map.of("daily", 1000, "weekly", 5000), null));
        assertStatus(200, setLimits(user, Map.of("daily", 3000), securityApproval(user)));
        assertAmount("3000", limits(user).path("pendingDaily"));

        // Lowering the weekly limit leaves the waiting daily raise as it was, and its clock
        var before = jdbc.queryForObject("select limit_raise_at from account_controls where user_id = ?",
                java.sql.Timestamp.class, user.getId());
        assertStatus(200, setLimits(user, Map.of("weekly", 4000), null));
        assertAmount("3000", limits(user).path("pendingDaily"));
        assertEquals(before, jdbc.queryForObject("select limit_raise_at from account_controls where user_id = ?",
                java.sql.Timestamp.class, user.getId()));

        // Lowering the daily limit itself drops that raise
        assertStatus(200, setLimits(user, Map.of("daily", 500), null));
        JsonNode now = limits(user);
        assertTrue(now.path("pendingDaily").isNull());
        assertAmount("500", now.path("dailyLimit"));
    }

    @Test
    void theLimitsRequestNamesNoone() throws Exception {
        User user = newUser("1000");
        User other = newUser("1000");

        assertStatus(200, send(user, put("/api/limits/own?username=" + other.getUsername())
                .content("{\"daily\":100,\"username\":\"" + other.getUsername() + "\"}")));

        assertAmount("100", limits(user).path("ownDaily"));
        assertTrue(limits(other).path("ownDaily").isNull());
        assertEquals(401, mvc.perform(put("/api/limits/own").content("{\"daily\":100}")
                .contentType("application/json")).andReturn().getResponse().getStatus());
    }

    @Test
    void anOwnLimitHoldsUnderSimultaneousWithdrawals() throws Exception {
        User user = newUser("100000");
        assertStatus(200, setLimits(user, Map.of("daily", 3000), null));

        int attempts = 12;
        ExecutorService threads = Executors.newFixedThreadPool(attempts);
        CyclicBarrier start = new CyclicBarrier(attempts);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                results.add(threads.submit(() -> {
                    start.await();
                    try {
                        PaymentResult paid = pay(user, PaymentType.WITHDRAW, "1000", null, newKey());
                        return paid != null;
                    } catch (ApiException | VelocityLimitExceededException refused) {
                        return false;
                    }
                }));
            }
            long succeeded = 0;
            for (Future<Boolean> result : results) {
                if (result.get(60, TimeUnit.SECONDS)) {
                    succeeded++;
                }
            }
            assertEquals(3, succeeded);
        } finally {
            threads.shutdownNow();
        }
        assertBalance("97000", user);
        assertLedgerMatchesBalances();
    }

    @Test
    void aFreezeMadeBetweenSimultaneousWithdrawalsStopsTheRest() throws Exception {
        User user = newUser("100000");
        assertStatus(200, freeze(user));

        int attempts = 10;
        ExecutorService threads = Executors.newFixedThreadPool(attempts);
        CyclicBarrier start = new CyclicBarrier(attempts);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                results.add(threads.submit(() -> {
                    start.await();
                    try {
                        pay(user, PaymentType.WITHDRAW, "10", null, newKey());
                        return true;
                    } catch (ApiException refused) {
                        assertEquals("PAYMENTS_FROZEN", refused.getCode());
                        return false;
                    }
                }));
            }
            for (Future<Boolean> result : results) {
                assertFalse(result.get(60, TimeUnit.SECONDS));
            }
        } finally {
            threads.shutdownNow();
        }
        assertBalance("100000", user);
    }
}
