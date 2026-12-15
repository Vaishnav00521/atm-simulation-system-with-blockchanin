package com.global.atm_blockchain.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.schedule.ScheduledTransactionService;
import com.global.atm_blockchain.support.AuthTestSupport;
import com.global.atm_blockchain.support.SoftwareAuthenticator;
import com.global.atm_blockchain.support.TestDatabase;
import com.warrenstrange.googleauth.GoogleAuthenticator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Money leaves only with an approval of exactly that payment, made with a passkey or a code. */
class ApprovalTest extends AuthTestSupport {

    private static final String DAILY = "0 0 12 * * *";

    @Autowired private Environment environment;
    @Autowired private ScheduledTransactionService schedules;

    private final GoogleAuthenticator authenticator = new GoogleAuthenticator();

    private record Person(String username, Browser browser, String secret) {}

    /** A signed-in account with 1000 in it and, so far, no second factor. */
    private Person person() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        assertStatus(200, pay(browser, "deposit", Map.of("amount", 1000), UUID.randomUUID().toString(), null));
        return new Person(username, browser, null);
    }

    private Person withAuthenticatorApp() throws Exception {
        Person person = person();
        MockHttpServletResponse setup = person.browser.postJson("/api/totp/setup", Map.of("password", PASSWORD));
        assertStatus(200, setup);
        String secret = read(setup).get("secret").asText();
        assertStatus(200, person.browser.postJson("/api/totp/verify-setup", Map.of("code", code(secret))));
        return new Person(person.username, person.browser, secret);
    }

    private String code(String secret) {
        return String.format("%06d", authenticator.getTotpPassword(secret));
    }

    /** Stands for waiting half a minute: the next code is one the server has not seen. */
    private void newTimeStep(Person person) {
        jdbc.update("update users set totp_last_step = null where username = ?", person.username);
    }

    private MockHttpServletResponse pay(Browser browser, String kind, Map<String, Object> body, String key,
                                        String approval) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/payments/" + kind)
                .header("Idempotency-Key", key)
                .content(json.writeValueAsString(body));
        if (approval != null) {
            request.header("X-Approval", approval);
        }
        return browser.send(request);
    }

    private MockHttpServletResponse withdraw(Person person, String amount, String approval) throws Exception {
        return pay(person.browser, "withdraw", Map.of("amount", new BigDecimal(amount)),
                UUID.randomUUID().toString(), approval);
    }

    private static Map<String, Object> terms(String type, String amount, String recipient, String cron) {
        Map<String, Object> terms = new HashMap<>();
        terms.put("type", type);
        if (amount != null) {
            terms.put("amount", new BigDecimal(amount));
        }
        if (recipient != null) {
            terms.put("recipient", recipient);
        }
        if (cron != null) {
            terms.put("cronExpression", cron);
        }
        return terms;
    }

    private String approveWithCode(Person person, Map<String, Object> terms) throws Exception {
        newTimeStep(person);
        Map<String, Object> body = new HashMap<>(terms);
        body.put("code", code(person.secret));
        MockHttpServletResponse response = person.browser.postJson("/api/approvals/totp", body);
        assertStatus(200, response);
        return read(response).get("approvalId").asText();
    }

    private String balance(Browser browser) throws Exception {
        return read(browser.send(get("/api/dashboard/metrics"))).get("balance").decimalValue()
                .stripTrailingZeros().toPlainString();
    }

    private void assertRefused(String code, MockHttpServletResponse response) throws Exception {
        assertStatus(403, response);
        assertEquals(code, read(response).path("code").asText(), response.getContentAsString());
    }

    private int auditRows(Person person, String action) {
        return jdbc.queryForObject("select count(*) from audit_log where username = ? and action = ?",
                Integer.class, person.username, action);
    }

    @Test
    void withoutASecondFactorNothingLeavesTheAccount() throws Exception {
        Person person = person();
        Person other = person();

        assertRefused("APPROVAL_SETUP_REQUIRED", withdraw(person, "10", null));
        assertRefused("APPROVAL_SETUP_REQUIRED", pay(person.browser, "transfer",
                Map.of("amount", 10, "recipient", other.username), UUID.randomUUID().toString(), null));

        assertEquals("1000", balance(person.browser));
        assertEquals("1000", balance(other.browser));
        assertEquals(2, read(person.browser.send(get("/api/approvals/methods"))).size());
    }

    @Test
    void anApprovalPaysOnceForExactlyWhatWasApproved() throws Exception {
        Person person = withAuthenticatorApp();

        assertRefused("APPROVAL_REQUIRED", withdraw(person, "100", null));
        // Being asked to approve is not a failed payment
        assertEquals(0, auditRows(person, "WITHDRAW_FAILED"));

        String approval = approveWithCode(person, terms("WITHDRAW", "100", null, null));
        assertRefused("APPROVAL_INVALID", withdraw(person, "101", approval));
        assertEquals("1000", balance(person.browser));

        String key = UUID.randomUUID().toString();
        MockHttpServletResponse paid = pay(person.browser, "withdraw", Map.of("amount", 100), key, approval);
        assertStatus(200, paid);
        assertRefused("APPROVAL_INVALID", withdraw(person, "100", approval));

        // The same request again is answered from the record, and needs no new approval
        MockHttpServletResponse again = pay(person.browser, "withdraw", Map.of("amount", 100), key, null);
        assertStatus(200, again);
        assertEquals(read(paid).get("reference"), read(again).get("reference"));
        assertEquals("900", balance(person.browser));
    }

    @Test
    void anApprovalNamesItsRecipient() throws Exception {
        Person person = withAuthenticatorApp();
        Person asha = person();
        Person mallory = person();
        String approval = approveWithCode(person, terms("TRANSFER", "50", asha.username.toUpperCase(), null));

        assertRefused("APPROVAL_INVALID", pay(person.browser, "transfer",
                Map.of("amount", 50, "recipient", mallory.username), UUID.randomUUID().toString(), approval));
        assertRefused("APPROVAL_INVALID", withdraw(person, "50", approval));
        assertStatus(200, pay(person.browser, "transfer",
                Map.of("amount", 50, "recipient", asha.username), UUID.randomUUID().toString(), approval));

        assertEquals("1050", balance(asha.browser));
        assertEquals("1000", balance(mallory.browser));
    }

    @Test
    void anApprovalIsNoUseToAnyoneElseNorAfterItExpires() throws Exception {
        Person person = withAuthenticatorApp();
        Person other = withAuthenticatorApp();
        String approval = approveWithCode(person, terms("WITHDRAW", "10", null, null));

        assertRefused("APPROVAL_INVALID", withdraw(other, "10", approval));

        // Only the owner of the database can move the expiry: the application cannot
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "update payment_approvals set expires_at = now() + interval '1 day'"));
        new JdbcTemplate(new DriverManagerDataSource(environment.getProperty("spring.datasource.url"),
                TestDatabase.OWNER, TestDatabase.PASSWORD))
                .update("update payment_approvals set expires_at = now() - interval '1 second' where id = ?",
                        UUID.fromString(approval));
        assertRefused("APPROVAL_INVALID", withdraw(person, "10", approval));
        assertRefused("APPROVAL_INVALID", withdraw(person, "10", "not-an-approval"));
    }

    @Test
    void aWrongOrReusedCodeApprovesNothing() throws Exception {
        Person person = withAuthenticatorApp();
        newTimeStep(person);
        String code = code(person.secret);
        Map<String, Object> body = terms("WITHDRAW", "10", null, null);
        body.put("code", code);
        assertStatus(200, person.browser.postJson("/api/approvals/totp", body));

        assertStatus(403, person.browser.postJson("/api/approvals/totp", body));

        body.put("code", "000000".equals(code) ? "111111" : "000000");
        assertStatus(403, person.browser.postJson("/api/approvals/totp", body));
        assertEquals(2, auditRows(person, "APPROVAL_FAILED"));
    }

    @Test
    void aPasskeyApprovesWhatItWasAskedAbout() throws Exception {
        Person person = person();
        SoftwareAuthenticator passkey = addPasskey(person.browser);

        assertRefused("APPROVAL_REQUIRED", withdraw(person, "25", null));
        JsonNode options = read(person.browser.postJson("/api/approvals/passkey/start",
                terms("WITHDRAW", "25", null, null)));
        Map<String, Object> answer = Map.of("ceremonyId", options.get("ceremonyId").asText(),
                "responseJson", passkey.get(options));
        MockHttpServletResponse finished = person.browser.postJson("/api/approvals/passkey/finish", answer);
        assertStatus(200, finished);
        String approval = read(finished).get("approvalId").asText();

        // A challenge is answered once
        assertStatus(400, person.browser.postJson("/api/approvals/passkey/finish", answer));
        assertRefused("APPROVAL_INVALID", withdraw(person, "26", approval));
        assertStatus(200, withdraw(person, "25", approval));
        assertEquals("975", balance(person.browser));
    }

    @Test
    void someoneElsesPasskeyApprovesNothing() throws Exception {
        Person person = person();
        addPasskey(person.browser);
        SoftwareAuthenticator theirs = addPasskey(person().browser);
        JsonNode options = read(person.browser.postJson("/api/approvals/passkey/start",
                terms("WITHDRAW", "25", null, null)));

        assertStatus(403, person.browser.postJson("/api/approvals/passkey/finish",
                Map.of("ceremonyId", options.get("ceremonyId").asText(), "responseJson", theirs.get(options))));
    }

    @Test
    void oneApprovalPaysOnceHoweverManyRequestsArrive() throws Exception {
        Person person = withAuthenticatorApp();
        String approval = approveWithCode(person, terms("WITHDRAW", "100", null, null));
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> answers = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                answers.add(pool.submit(() -> {
                    start.await();
                    return withdraw(person, "100", approval).getStatus();
                }));
            }
            start.countDown();
            int paid = 0;
            for (Future<Integer> answer : answers) {
                paid += answer.get() == 200 ? 1 : 0;
            }
            assertEquals(1, paid);
        } finally {
            pool.shutdown();
        }
        assertEquals("900", balance(person.browser));
    }

    @Test
    void addingOrRemovingAFactorNeedsAnExistingOne() throws Exception {
        Person person = person();
        SoftwareAuthenticator first = addPasskey(person.browser);
        long id = read(person.browser.send(get("/api/auth/webauthn/credentials"))).get(0).get("id").asLong();

        // The password alone, which a thief might have, is no longer enough
        assertRefused("APPROVAL_REQUIRED",
                person.browser.postJson("/api/auth/webauthn/register/start", Map.of("password", PASSWORD)));
        assertRefused("APPROVAL_REQUIRED", person.browser.postJson(
                "/api/auth/webauthn/credentials/" + id + "/remove", Map.of("password", PASSWORD)));
        assertRefused("APPROVAL_REQUIRED",
                person.browser.postJson("/api/totp/setup", Map.of("password", PASSWORD)));

        // An approval of a payment does not stand in for it, and the other way round
        String payment = approveWithPasskey(person.browser, first, terms("WITHDRAW", "5", null, null));
        assertRefused("APPROVAL_INVALID", person.browser.send(post("/api/totp/setup")
                .header("X-Approval", payment).content(json.writeValueAsString(Map.of("password", PASSWORD)))));
        String change = approveWithPasskey(person.browser, first, terms("CHANGE_SECURITY", null, null, null));
        assertRefused("APPROVAL_INVALID", withdraw(person, "5", change));
        assertStatus(200, person.browser.send(post("/api/totp/setup")
                .header("X-Approval", change).content(json.writeValueAsString(Map.of("password", PASSWORD)))));
    }

    @Test
    void aStandingOrderIsApprovedWhenItIsMade() throws Exception {
        Person person = withAuthenticatorApp();
        String body = json.writeValueAsString(
                Map.of("type", "WITHDRAW", "amount", 30, "cronExpression", DAILY));

        assertRefused("APPROVAL_REQUIRED", person.browser.send(post("/api/schedules").content(body)));
        // Approving one payment is not approving one every day, nor is another timetable this one
        for (Map<String, Object> wrong : List.of(terms("WITHDRAW", "30", null, null),
                terms("WITHDRAW", "30", null, "0 0 12 * * MON"))) {
            String approval = approveWithCode(person, wrong);
            assertRefused("APPROVAL_INVALID",
                    person.browser.send(post("/api/schedules").header("X-Approval", approval).content(body)));
        }
        String approval = approveWithCode(person, terms("WITHDRAW", "30", null, DAILY));
        MockHttpServletResponse made = person.browser.send(
                post("/api/schedules").header("X-Approval", approval).content(body));
        assertStatus(200, made);

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));
        assertEquals("970", balance(person.browser));
    }

    @Test
    void aStandingOrderThatWasNeverApprovedIsSwitchedOffNotPaid() throws Exception {
        Person person = person();
        jdbc.update("insert into scheduled_transactions (user_id, type, currency, amount, cron_expression, active, "
                + "next_execution_time) select id, 'WITHDRAW', 'INR', 1, ?, true, current_timestamp "
                + "from users where username = ?", DAILY, person.username);

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));

        assertEquals("1000", balance(person.browser));
        assertEquals(1, auditRows(person, "SCHEDULE_FAILED"));
        assertFalse(jdbc.queryForObject("select s.active from scheduled_transactions s join users u "
                + "on u.id = s.user_id where u.username = ?", Boolean.class, person.username));
    }
}
