package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.support.AuthTestSupport;
import com.warrenstrange.googleauth.GoogleAuthenticator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Changing what protects an account asks for more than an open session, and is recorded. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AccountProtectionTest extends AuthTestSupport {

    private static final String NEW_PASSWORD = "a-different-long-phrase";

    private static Map<String, String> change(String current, String next) {
        return Map.of("password", current, "newPassword", next);
    }

    @Test
    void aPasswordCanBeChangedAndEverySessionEnds() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);
        Browser elsewhere = new Browser();
        assertStatus(200, elsewhere.login(name, PASSWORD));

        assertStatus(200, browser.postJson("/api/auth/password", change(PASSWORD, NEW_PASSWORD)));

        assertFalse(elsewhere.isSignedIn());
        assertFalse(browser.isSignedIn());
        assertStatus(401, new Browser().login(name, PASSWORD));
        assertStatus(200, new Browser().login(name, NEW_PASSWORD));
    }

    @Test
    void theCurrentPasswordAndAnAcceptableNewOneAreRequired() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);

        assertStatus(403, browser.postJson("/api/auth/password", change("not-the-password", NEW_PASSWORD)));
        assertStatus(400, browser.postJson("/api/auth/password", change(PASSWORD, "short")));
        assertStatus(401, new Browser().postJson("/api/auth/password", change(PASSWORD, NEW_PASSWORD)));

        assertTrue(browser.isSignedIn());
        assertStatus(200, new Browser().login(name, PASSWORD));
    }

    @Test
    void withTwoFactorOnAPasswordChangeNeedsACodeToo() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);
        String secret = read(browser.postJson("/api/totp/setup", Map.of("password", PASSWORD))).get("secret").asText();
        String code = String.format("%06d", new GoogleAuthenticator().getTotpPassword(secret));
        assertStatus(200, browser.postJson("/api/totp/verify-setup", Map.of("code", code)));

        assertStatus(403, browser.postJson("/api/auth/password", change(PASSWORD, NEW_PASSWORD)));

        jdbc.update("update users set totp_last_step = null where username = ?", name);
        assertStatus(200, browser.postJson("/api/auth/password", Map.of("password", PASSWORD,
                "newPassword", NEW_PASSWORD,
                "code", String.format("%06d", new GoogleAuthenticator().getTotpPassword(secret)))));
    }

    @Test
    void thePhraseShownAtSignInCannotBeChangedWithoutThePassword() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);

        assertStatus(403, browser.send(put("/api/auth/anti-phishing").content("{\"phrase\":\"gotcha\"}")));
        assertStatus(200, browser.send(put("/api/auth/anti-phishing")
                .content(json.writeValueAsString(Map.of("phrase", "blue heron", "password", PASSWORD)))));
    }

    @Test
    void theGuessingLimitHoldsWhenGuessesArriveTogether() throws Exception {
        String name = newUsername();
        registered(name);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(30);
        try {
            var answers = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 30; i++) {
                Browser attacker = new Browser();
                answers.add(pool.submit(() -> {
                    start.await();
                    return attacker.login(name, "not-the-password").getStatus();
                }));
            }
            start.countDown();
            int checked = 0;
            for (var answer : answers) {
                checked += answer.get() == 401 ? 1 : 0;
            }
            assertEquals(10, checked, "no more passwords than the limit may be tried");
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void theScheduleLimitHoldsWhenRequestsArriveTogether() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);
        String schedule = json.writeValueAsString(Map.of("type", "DEPOSIT", "amount", 1,
                "cronExpression", "0 0 9 * * *"));
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(8);
        try {
            for (int i = 0; i < 19; i++) {
                jdbc.update("insert into scheduled_transactions (user_id, type, currency, amount, cron_expression, "
                        + "active, next_execution_time) select id, 'WITHDRAW', 'INR', 1, '0 0 9 * * *', true, "
                        + "current_timestamp + interval '1 day' from users where username = ?", name);
            }
            var answers = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 8; i++) {
                answers.add(pool.submit(() -> {
                    start.await();
                    return browser.send(post("/api/schedules").content(schedule)).getStatus();
                }));
            }
            start.countDown();
            for (var answer : answers) {
                answer.get();
            }
            assertEquals(20, jdbc.queryForObject("select count(*) from scheduled_transactions s join users u "
                    + "on u.id = s.user_id where u.username = ? and s.active", Integer.class, name));
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void anOversizedRequestBodyIsNotReadToTheEnd() throws Exception {
        assertStatus(400, new Browser().login("nobody", "x".repeat(300_000)));
    }

    @Test
    void theAccountHistoryShowsWhereAChangeCameFrom() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);
        assertStatus(200, browser.send(put("/api/auth/anti-phishing")
                .content(json.writeValueAsString(Map.of("phrase", "blue heron", "password", PASSWORD)))));
        assertStatus(200, browser.send(get("/api/export/transactions/csv")));

        for (String action : new String[]{"ANTI_PHISHING_SET", "TAX_EXPORT"}) {
            assertEquals(browser.address, jdbc.queryForObject(
                    "select ip_address from audit_log where username = ? and action = ?",
                    String.class, name, action), action);
        }
    }
}
