package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The bank's side of the link, end to end against a stand-in Cashflow Platform: consent, the one-time
 * code, the event that is written with the payment, signed delivery, retries, dead letters, Retry,
 * disconnecting, another person's data, and the daily comparison.
 */
@SpringBootTest(properties = {
        "app.integration.enabled=true",
        "app.integration.max-attempts=3",
        "app.integration.bank-to-cashflow-secret=" + IntegrationFlowTest.BANK_SECRET,
        "app.integration.cashflow-to-bank-secret=" + IntegrationFlowTest.CASHFLOW_SECRET,
        "app.integration.cashflow-to-bank-secret-previous=" + IntegrationFlowTest.CASHFLOW_SECRET_OLD})
class IntegrationFlowTest extends ApiTestSupport {

    // Fixed values for tests only: base64 of 32 bytes each
    static final String BANK_SECRET = "YmFuay10by1jYXNoZmxvdy10ZXN0LXNlY3JldC0wMDE=";
    static final String CASHFLOW_SECRET = "Y2FzaGZsb3ctdG8tYmFuay10ZXN0LXNlY3JldC0wMDE=";
    static final String CASHFLOW_SECRET_OLD = "Y2FzaGZsb3ctdG8tYmFuay1vbGQtc2VjcmV0LS0tLTAwMQ==";

    private static final FakeCashflow PEER;

    static {
        try {
            PEER = new FakeCashflow(BANK_SECRET);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void peerAddress(DynamicPropertyRegistry registry) {
        registry.add("app.integration.cashflow-service-url", PEER::url);
    }

    @AfterAll
    static void stopPeer() {
        PEER.stop();
    }

    @Autowired private OutboxDispatcher dispatcher;
    @Autowired private IntegrationReconciliation reconciliation;

    @BeforeEach
    void freshPeer() {
        PEER.reset();
        // Events other tests left waiting must not be counted or sent in this one
        jdbc.update("update integration_outbox set status = 'DROPPED' where status = 'PENDING'");
    }

    // ---- helpers ------------------------------------------------------------------------------

    private String approval(User user) {
        return approvals.grant(user, Approvals.Terms.SECURITY_CHANGE, Approvals.Method.TOTP, "test")
                .approvalId().toString();
    }

    private MockHttpServletResponse makeLink(User user, String scopes) throws Exception {
        return send(user, post("/api/v1/integration/links").header("X-Approval", approval(user))
                .content("{\"scopes\":" + scopes + ",\"consentVersion\":\"2026-12\"}"));
    }

    /** Consent in the bank and the code entered in the Cashflow Platform: a link that is connected. */
    private UUID connect(User user, String scopes) throws Exception {
        JsonNode made = body(assertStatus(201, makeLink(user, scopes)));
        assertStatus(200, signed("POST", "/api/v1/service/links/redeem", null,
                "{\"code\":\"" + made.path("code").asText() + "\",\"businessId\":7}", CASHFLOW_SECRET));
        return UUID.fromString(made.path("linkId").asText());
    }

    private UUID connect(User user) throws Exception {
        return connect(user, "[\"TRANSACTIONS\"]");
    }

    private MockHttpServletResponse signed(String method, String path, String query, String content, String secret)
            throws Exception {
        return signedAt(method, path, query, content, secret, Instant.now().getEpochSecond());
    }

    private MockHttpServletResponse signedAt(String method, String path, String query, String content, String secret,
                                             long timestamp) throws Exception {
        byte[] bytes = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method),
                path + (query == null ? "" : "?" + query));
        request.header("X-Service-Id", "cashflow").header("X-Key-Id", "1").header("X-Timestamp", timestamp)
                .header("X-Signature", ServiceSignature.sign(secret, method, path, query, timestamp, bytes))
                .contentType("application/json");
        if (content != null) {
            request.content(bytes);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static MockHttpServletResponse assertStatus(int expected, MockHttpServletResponse response)
            throws Exception {
        assertEquals(expected, response.getStatus(), response.getContentAsString());
        return response;
    }

    private List<Map<String, Object>> outbox(UUID linkId) {
        return jdbc.queryForList("select * from integration_outbox where link_id = ? order by sequence", linkId);
    }

    private void makeAllDue() {
        jdbc.update("update integration_outbox set next_attempt_at = now() where status = 'PENDING'");
    }

    private JsonNode link(User user, UUID id) throws Exception {
        return body(assertStatus(200, send(user, get("/api/v1/integration/links/" + id))));
    }

    private static boolean sameAmount(String expected, Object actual) {
        return new BigDecimal(expected).compareTo((BigDecimal) actual) == 0;
    }

    // ---- consent and the code -----------------------------------------------------------------

    @Test
    void theConfigTellsTheWebAppThatTheConnectionIsOn() throws Exception {
        assertEquals("true", body(send(newUser("10"), get("/api/config"))).path("controls").path("integration").toString());
    }

    @Test
    void sharingNeedsAnApprovalAndTheScopesMustBeKnown() throws Exception {
        User user = newUser("100");
        // No approval: refused, and nothing is made
        assertStatus(403, send(user, post("/api/v1/integration/links")
                .content("{\"scopes\":[\"TRANSACTIONS\"],\"consentVersion\":\"2026-12\"}")));
        assertEquals(0, jdbc.queryForObject("select count(*) from integration_links where user_id = ?",
                Integer.class, user.getId()));

        assertStatus(400, makeLink(user, "[\"BALANCE\"]"));
        assertStatus(400, makeLink(user, "[\"TRANSACTIONS\",\"EVERYTHING\"]"));
        assertStatus(400, makeLink(user, "[]"));
        assertStatus(400, send(user, post("/api/v1/integration/links").header("X-Approval", approval(user))
                .content("{\"scopes\":[\"TRANSACTIONS\"],\"consentVersion\":\"\"}")));
    }

    @Test
    void theCodeIsShownOnceAndOnlyItsHashIsKept() throws Exception {
        User user = newUser("100");
        JsonNode made = body(assertStatus(201, makeLink(user, "[\"TRANSACTIONS\"]")));
        String code = made.path("code").asText();
        assertTrue(code.matches("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}"), code);

        Map<String, Object> row = jdbc.queryForMap("select * from integration_links where id = ?",
                UUID.fromString(made.path("linkId").asText()));
        assertEquals("PENDING", row.get("state"));
        assertEquals(64, row.get("code_hash").toString().length());
        assertFalse(row.values().stream().anyMatch(value -> code.equals(String.valueOf(value))));
        // Listing never shows it again
        assertFalse(send(user, get("/api/v1/integration/links")).getContentAsString().contains(code));
    }

    @Test
    void aSecondLinkWaitsUntilTheFirstIsDisconnected() throws Exception {
        User user = newUser("100");
        UUID first = connect(user);
        assertStatus(409, makeLink(user, "[\"TRANSACTIONS\"]"));
        assertStatus(204, send(user, delete("/api/v1/integration/links/" + first)));
        assertStatus(201, makeLink(user, "[\"TRANSACTIONS\"]"));
    }

    @Test
    void aCodeWorksOnceAndTheSameAnswerComesForEveryWrongOne() throws Exception {
        User user = newUser("100");
        JsonNode made = body(assertStatus(201, makeLink(user, "[\"TRANSACTIONS\",\"BALANCE\"]")));
        String redeem = "{\"code\":\"" + made.path("code").asText() + "\",\"businessId\":7}";

        assertStatus(404, signed("POST", "/api/v1/service/links/redeem", null,
                "{\"code\":\"ZZZZZZZZ\",\"businessId\":7}", CASHFLOW_SECRET));
        JsonNode ok = body(assertStatus(200, signed("POST", "/api/v1/service/links/redeem", null, redeem,
                CASHFLOW_SECRET)));
        assertEquals("CONNECTED", ok.path("state").asText());
        assertEquals("BALANCE", ok.path("scopes").get(0).asText());
        assertEquals("TRANSACTIONS", ok.path("scopes").get(1).asText());
        // Used: gone, and the same answer as one that never existed
        assertStatus(404, signed("POST", "/api/v1/service/links/redeem", null, redeem, CASHFLOW_SECRET));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from integration_links where id = ? and cashflow_business_id = 7 and code_hash is null",
                Integer.class, UUID.fromString(made.path("linkId").asText())));
    }

    @Test
    void anExpiredCodeIsRefusedLikeAnyOther() throws Exception {
        User user = newUser("100");
        JsonNode made = body(assertStatus(201, makeLink(user, "[\"TRANSACTIONS\"]")));
        jdbc.update("update integration_links set code_expires_at = now() - interval '1 minute' where id = ?",
                UUID.fromString(made.path("linkId").asText()));
        assertStatus(404, signed("POST", "/api/v1/service/links/redeem", null,
                "{\"code\":\"" + made.path("code").asText() + "\",\"businessId\":7}", CASHFLOW_SECRET));
        // And an expired code does not stop a new one being made
        assertStatus(201, makeLink(user, "[\"TRANSACTIONS\"]"));
    }

    @Test
    void serviceEndpointsAcceptOnlyACorrectSignatureAndAnswerEveryFailureAlike() throws Exception {
        User user = newUser("100");
        String content = "{\"code\":\"ABCDEFGH\",\"businessId\":7}";
        String path = "/api/v1/service/links/redeem";
        byte[] original = content.getBytes(StandardCharsets.UTF_8);
        long now = Instant.now().getEpochSecond();

        // No signature at all
        MockHttpServletResponse none = assertStatus(401, mvc.perform(post(path).content(content)
                .contentType("application/json")).andReturn().getResponse());
        // A person's own token is not a signature
        MockHttpServletResponse token = assertStatus(401, send(user, post(path).content(content)));
        // The wrong secret, a stale clock, a clock ahead, a body changed after signing, the wrong service name
        MockHttpServletResponse wrongSecret = assertStatus(401, signed("POST", path, null, content, BANK_SECRET));
        MockHttpServletResponse stale = assertStatus(401, signedAt("POST", path, null, content, CASHFLOW_SECRET,
                now - 600));
        MockHttpServletResponse ahead = assertStatus(401, signedAt("POST", path, null, content, CASHFLOW_SECRET,
                now + 600));
        MockHttpServletResponse tampered = assertStatus(401, mvc.perform(post(path)
                .header("X-Service-Id", "cashflow").header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(CASHFLOW_SECRET, "POST", path, null, now, original))
                .contentType("application/json").content(content.replace("7", "8"))).andReturn().getResponse());
        MockHttpServletResponse notYou = assertStatus(401, mvc.perform(post(path)
                .header("X-Service-Id", "bank").header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(CASHFLOW_SECRET, "POST", path, null, now, original))
                .contentType("application/json").content(content)).andReturn().getResponse());

        // Every reason gives the very same answer
        String same = withoutRequestId(none);
        for (MockHttpServletResponse other : List.of(token, wrongSecret, stale, ahead, tampered, notYou)) {
            assertEquals(same, withoutRequestId(other));
        }
        assertFalse(same.toLowerCase().contains("signature"));
    }

    private static String withoutRequestId(MockHttpServletResponse response) throws Exception {
        return response.getContentAsString().replaceAll("\"requestId\":\"[^\"]*\"", "");
    }

    @Test
    void theOldSecretStillWorksWhileTheSecretIsBeingChanged() throws Exception {
        User user = newUser("100");
        UUID id = connect(user);
        assertStatus(204, signed("POST", "/api/v1/service/links/" + id + "/disconnect", null, null,
                CASHFLOW_SECRET_OLD));
        // Ending a link twice is harmless
        assertStatus(204, signed("POST", "/api/v1/service/links/" + id + "/disconnect", null, null, CASHFLOW_SECRET));
        assertEquals("DISCONNECTED", link(user, id).path("state").asText());
        assertStatus(404, signed("POST", "/api/v1/service/links/" + UUID.randomUUID() + "/disconnect", null, null,
                CASHFLOW_SECRET));
    }

    // ---- the event is written with the payment --------------------------------------------------

    @Test
    void aLinkedPersonsPaymentIsQueuedWithoutThingsTheyDidNotShare() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        pay(user, PaymentType.WITHDRAW, "30.00", null, newKey());

        List<Map<String, Object>> events = outbox(id);
        assertEquals(2, events.size());
        assertEquals(List.of("DEPOSIT", "WITHDRAWAL"), events.stream().map(e -> e.get("kind")).toList());
        assertEquals(List.of(1L, 2L), events.stream().map(e -> e.get("sequence")).toList());
        assertEquals("PENDING", events.get(0).get("status"));
        assertTrue(sameAmount("100.00", events.get(0).get("amount")));
        // The balance was not agreed to
        assertNull(events.get(0).get("balance_after"));
        assertNotNull(events.get(0).get("trace_id"));
    }

    @Test
    void theBalanceTravelsOnlyWhenThePersonAgreedToIt() throws Exception {
        User user = newUser("0");
        UUID id = connect(user, "[\"TRANSACTIONS\",\"BALANCE\"]");
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        pay(user, PaymentType.WITHDRAW, "30.00", null, newKey());
        List<Map<String, Object>> events = outbox(id);
        assertTrue(sameAmount("100.00", events.get(0).get("balance_after")));
        assertTrue(sameAmount("70.00", events.get(1).get("balance_after")));
    }

    @Test
    void aRefusedPaymentLeavesNoEventBehind() throws Exception {
        User user = newUser("10");
        UUID id = connect(user);
        assertThrows(ApiException.class, () -> pay(user, PaymentType.WITHDRAW, "50.00", null, newKey()));
        assertEquals(0, outbox(id).size());
        assertBalance("10", user);
    }

    @Test
    void aPaymentIsUndoneIfItsEventCannotBeWritten() throws Exception {
        User user = newUser("100");
        UUID id = connect(user);
        // Make the event impossible to store: the payment must not stand without it
        asOwner().update("alter table integration_outbox add constraint no_events check (false) not valid");
        try {
            assertThrows(RuntimeException.class, () -> pay(user, PaymentType.WITHDRAW, "10.00", null, newKey()));
        } finally {
            asOwner().update("alter table integration_outbox drop constraint no_events");
        }
        assertBalance("100", user);
        assertEquals(0, outbox(id).size());
        assertLedgerMatchesBalances();
    }

    @Test
    void aTransferIsQueuedForEachLinkedPersonAndOnlyThem() throws Exception {
        User sender = newUser("500");
        User receiver = newUser("0");
        User bystander = newUser("0");
        UUID senderLink = connect(sender);
        UUID receiverLink = connect(receiver);
        UUID bystanderLink = connect(bystander);

        pay(sender, PaymentType.TRANSFER, "40.00", receiver.getUsername(), newKey());

        assertEquals("TRANSFER_OUT", outbox(senderLink).get(0).get("kind"));
        assertEquals("TRANSFER_IN", outbox(receiverLink).get(0).get("kind"));
        assertEquals(0, outbox(bystanderLink).size());

        // A transfer to someone not linked queues only the linked side
        User plain = newUser("0");
        pay(sender, PaymentType.TRANSFER, "10.00", plain.getUsername(), newKey());
        assertEquals(2, outbox(senderLink).size());
    }

    @Test
    void aPersonWithoutALinkQueuesNothing() {
        User user = newUser("100");
        pay(user, PaymentType.WITHDRAW, "10.00", null, newKey());
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from integration_outbox o join integration_links l on l.id = o.link_id
                where l.user_id = ?""", Integer.class, user.getId()));
    }

    // ---- delivery ---------------------------------------------------------------------------

    @Test
    void anEventIsSentSignedAndCarriesOnlyWhatWasAgreed() throws Exception {
        User user = newNamedUser("asha" + UUID.randomUUID().toString().substring(0, 6), "0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());

        assertEquals(1, dispatcher.runOnce());

        FakeCashflow.Seen sent = PEER.to("/api/v1/service/events").get(0);
        assertTrue(sent.signatureOk(), "the signature must verify with the bank's secret");
        assertEquals("POST", sent.method());
        assertEquals("bank", sent.headers().get("X-Service-Id"));
        JsonNode event = json.readTree(sent.body());
        assertEquals("transaction.completed", event.path("type").asText());
        assertEquals(id.toString(), event.path("linkId").asText());
        assertEquals(1, event.path("sequence").asLong());
        assertDoesNotThrow(() -> UUID.fromString(event.path("eventId").asText()));
        assertDoesNotThrow(() -> Instant.parse(event.path("occurredAt").asText()));
        assertEquals("100.00", event.path("data").path("amount").asText());
        assertTrue(event.path("data").path("amount").isTextual(), "amounts are strings, never floating-point numbers");
        assertEquals("DEPOSIT", event.path("data").path("kind").asText());
        // Nothing else: no name, no reference, no balance
        Set<String> fields = new HashSet<>();
        event.path("data").fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("kind", "amount", "currency"), fields);
        assertFalse(sent.body().contains(user.getUsername()));
        // The trace id the payment was given is the one sent
        assertEquals(outbox(id).get(0).get("trace_id"), sent.headers().get("X-Trace-Id"));

        Map<String, Object> row = outbox(id).get(0);
        assertEquals("DELIVERED", row.get("status"));
        assertNotNull(row.get("delivered_at"));
        assertNotNull(jdbc.queryForObject("select last_sync_at from integration_links where id = ?", Object.class, id));
        assertEquals(0, dispatcher.runOnce(), "a delivered event is not sent again");
    }

    @Test
    void aDuplicateAnswerCountsAsDelivered() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "5.00", null, newKey());
        PEER.mode = FakeCashflow.Mode.DUPLICATE;
        dispatcher.runOnce();
        assertEquals("DELIVERED", outbox(id).get(0).get("status"));
    }

    @Test
    void whenTheReceiverIsDownEventsWaitRetryThenFailAndRetryDeliversThem() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        PEER.status = 503;

        // First try fails: waits about half a minute, still queued
        assertEquals(1, dispatcher.runOnce());
        Map<String, Object> row = outbox(id).get(0);
        assertEquals("PENDING", row.get("status"));
        assertEquals(1, row.get("attempts"));
        Instant next = ((Timestamp) row.get("next_attempt_at")).toInstant();
        assertTrue(next.isAfter(Instant.now().plusSeconds(20)) && next.isBefore(Instant.now().plusSeconds(60)),
                next.toString());
        assertEquals("SYNCING", link(user, id).path("state").asText());
        assertEquals(0, dispatcher.runOnce(), "not due yet");

        // Second and third (the last allowed) fail
        makeAllDue();
        dispatcher.runOnce();
        makeAllDue();
        dispatcher.runOnce();

        row = outbox(id).get(0);
        assertEquals("DEAD", row.get("status"));
        assertEquals(3, row.get("attempts"));
        assertTrue(row.get("last_error").toString().contains("Gave up after 3 tries"));
        assertFalse(row.get("last_error").toString().contains("100"), "a reason carries no amounts");
        assertEquals(1, jdbc.queryForObject("select count(*) from integration_dead_letter where event_id = ?",
                Integer.class, row.get("event_id")));
        JsonNode state = link(user, id);
        assertEquals("ERROR", state.path("state").asText());
        assertEquals(1, state.path("counts").path("failed").asInt());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from audit_log where username = ? and action = 'INTEGRATION_EVENT_FAILED'",
                Integer.class, user.getUsername()));
        // Dead letters are not tried by themselves
        makeAllDue();
        assertEquals(0, dispatcher.runOnce());

        // The person asks again, after the receiver is back
        PEER.status = 202;
        UUID eventId = (UUID) row.get("event_id");
        JsonNode retried = body(assertStatus(202, send(user,
                post("/api/v1/integration/events/" + eventId + "/retry"))));
        assertEquals("RETRYING", retried.path("status").asText());
        assertEquals(0, retried.path("attempts").asInt());
        assertEquals(1, dispatcher.runOnce());
        assertEquals("DELIVERED", outbox(id).get(0).get("status"));
        assertEquals("CONNECTED", link(user, id).path("state").asText());
        assertNotNull(jdbc.queryForObject("select retried_at from integration_dead_letter where event_id = ?",
                Object.class, eventId));
        // And only a failed event can be asked for again
        assertStatus(409, send(user, post("/api/v1/integration/events/" + eventId + "/retry")));
    }

    @Test
    void aLostConnectionIsRetriedLikeAnyOtherFailure() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        PEER.mode = FakeCashflow.Mode.DROP;
        dispatcher.runOnce();
        Map<String, Object> row = outbox(id).get(0);
        assertEquals("PENDING", row.get("status"));
        assertNotNull(row.get("last_error"));
    }

    @Test
    void anEventTheReceiverCallsInvalidIsNotRetried() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        PEER.status = 422;
        dispatcher.runOnce();
        Map<String, Object> row = outbox(id).get(0);
        assertEquals("DEAD", row.get("status"));
        assertEquals(1, row.get("attempts"));
        assertTrue(row.get("last_error").toString().contains("invalid"));
    }

    @Test
    void aWrongKeyAtTheOtherEndIsRetriedBecauseAKeyCanBeFixed() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        PEER.status = 401;
        dispatcher.runOnce();
        assertEquals("PENDING", outbox(id).get(0).get("status"));
        assertTrue(outbox(id).get(0).get("last_error").toString().contains("secrets"));
    }

    @Test
    void whenToldToSlowDownTheBankWaitsAtLeastThatLong() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        PEER.status = 429;
        PEER.retryAfter = "3600";
        dispatcher.runOnce();
        Instant next = ((Timestamp) outbox(id).get(0).get("next_attempt_at")).toInstant();
        assertTrue(next.isAfter(Instant.now().plusSeconds(3500)), next.toString());
    }

    @Test
    void pausedMeansNothingIsSentButNothingIsLost() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        assertEquals("PAUSED", body(assertStatus(200, send(user, patch("/api/v1/integration/links/" + id)
                .content("{\"paused\":true}")))).path("state").asText());
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        assertEquals(1, outbox(id).size(), "still recorded while paused");
        assertEquals(0, dispatcher.runOnce());
        assertTrue(PEER.seen.isEmpty());

        assertStatus(200, send(user, patch("/api/v1/integration/links/" + id).content("{\"paused\":false}")));
        assertEquals(1, dispatcher.runOnce());
        assertEquals("DELIVERED", outbox(id).get(0).get("status"));
        assertStatus(409, send(user, patch("/api/v1/integration/links/" + id).content("{\"paused\":false}")));
    }

    @Test
    void disconnectingStopsEverythingAndTellsTheOtherSide() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());

        assertStatus(204, send(user, delete("/api/v1/integration/links/" + id)));
        assertEquals("DROPPED", outbox(id).get(0).get("status"));
        assertEquals(0, dispatcher.runOnce());
        assertEquals(1, PEER.to("/disconnect").size());
        assertTrue(PEER.to("/disconnect").get(0).signatureOk());

        pay(user, PaymentType.DEPOSIT, "5.00", null, newKey());
        assertEquals(1, outbox(id).size(), "nothing is queued after disconnecting");
        // Doing it again is harmless
        assertStatus(204, send(user, delete("/api/v1/integration/links/" + id)));
    }

    @Test
    void aLinkEndsEvenIfTheOtherSideCannotBeTold() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        PEER.mode = FakeCashflow.Mode.DROP;
        assertStatus(204, send(user, delete("/api/v1/integration/links/" + id)));
        assertEquals("DISCONNECTED", link(user, id).path("state").asText());
    }

    // ---- whose it is --------------------------------------------------------------------------

    @Test
    void anotherPersonsLinksAndEventsAreNotFound() throws Exception {
        User owner = newUser("0");
        User other = newUser("0");
        UUID id = connect(owner);
        pay(owner, PaymentType.DEPOSIT, "100.00", null, newKey());
        PEER.status = 422;
        dispatcher.runOnce();
        UUID eventId = (UUID) outbox(id).get(0).get("event_id");

        assertStatus(404, send(other, get("/api/v1/integration/links/" + id)));
        assertStatus(404, send(other, patch("/api/v1/integration/links/" + id).content("{\"paused\":true}")));
        assertStatus(404, send(other, delete("/api/v1/integration/links/" + id)));
        assertStatus(404, send(other, post("/api/v1/integration/events/" + eventId + "/retry")));
        assertStatus(404, send(other, get("/api/v1/integration/summary?linkId=" + id)));
        assertEquals(0, body(send(other, get("/api/v1/integration/links"))).size());
        assertEquals(0, body(assertStatus(200, send(other, get("/api/v1/integration/events"))))
                .path("totalElements").asInt());
        // And nothing happened to it
        assertEquals("DEAD", outbox(id).get(0).get("status"));
        assertEquals("ERROR", link(owner, id).path("state").asText());
        // Not signed in at all
        assertStatus(401, mvc.perform(get("/api/v1/integration/links")).andReturn().getResponse());
    }

    @Test
    void theHistoryListsWhatWasSentNewestFirstAndCanBeFiltered() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        dispatcher.runOnce();
        pay(user, PaymentType.DEPOSIT, "7.00", null, newKey());

        JsonNode all = body(assertStatus(200, send(user, get("/api/v1/integration/events?linkId=" + id))));
        assertEquals(2, all.path("totalElements").asInt());
        assertEquals("7.00", all.path("events").get(0).path("amount").asText());
        assertEquals("RETRYING", all.path("events").get(0).path("status").asText());
        assertEquals("DELIVERED", all.path("events").get(1).path("status").asText());
        assertEquals(1, body(send(user, get("/api/v1/integration/events?status=DELIVERED")))
                .path("totalElements").asInt());
        assertStatus(400, send(user, get("/api/v1/integration/events?status=NONSENSE")));
        assertEquals(3, all.path("events").get(0).path("maxAttempts").asInt());
    }

    // ---- the daily comparison -------------------------------------------------------------------

    private static String summaryOf(LocalDate day, int count, String in, String out) {
        return "{\"date\":\"" + day + "\",\"count\":" + count + ",\"moneyIn\":\"" + in + "\",\"moneyOut\":\"" + out
                + "\",\"lastSequence\":" + count + "}";
    }

    private IntegrationReconciliation.Result compare(UUID id, LocalDate day) {
        return reconciliation.reconcile(day).stream().filter(result -> result.linkId().equals(id)).findFirst()
                .orElseThrow();
    }

    @Test
    void theDailyComparisonReportsADifferenceAndDoesNotRepairIt() throws Exception {
        User user = newUser("0");
        UUID id = connect(user);
        pay(user, PaymentType.DEPOSIT, "100.00", null, newKey());
        pay(user, PaymentType.WITHDRAW, "30.00", null, newKey());
        dispatcher.runOnce();
        LocalDate today = LocalDate.now(IntegrationReconciliation.BANK_DAY);

        // The other side agrees
        PEER.summary = summaryOf(today, 2, "100.00", "30.00");
        IntegrationReconciliation.Result agreed = compare(id, today);
        assertTrue(agreed.ok(), agreed.note());
        assertEquals("CONNECTED", link(user, id).path("state").asText());

        // It holds less than the bank sent
        PEER.summary = summaryOf(today, 1, "100.00", "0.00");
        assertFalse(compare(id, today).ok());
        JsonNode state = link(user, id);
        assertEquals("ERROR", state.path("state").asText());
        assertTrue(state.path("problem").asText().contains(today.toString()));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from audit_log where username = ? and action = 'INTEGRATION_MISMATCH'",
                Integer.class, user.getUsername()));
        // Reported, not repaired: nothing was queued or sent again
        assertEquals(2, outbox(id).size());
        assertEquals(2, PEER.to("/api/v1/service/events").size());
        assertEquals(2, jdbc.queryForObject("select count(*) from integration_reconciliation where link_id = ?",
                Integer.class, id));

        // Agreeing again clears it
        PEER.summary = summaryOf(today, 2, "100.00", "30.00");
        compare(id, today);
        assertEquals("CONNECTED", link(user, id).path("state").asText());
    }

    @Test
    void theComparisonOnlyCountsWhatHappenedAfterTheLinkBegan() throws Exception {
        User user = newUser("0");
        pay(user, PaymentType.DEPOSIT, "999.00", null, newKey());
        UUID id = connect(user);
        LocalDate today = LocalDate.now(IntegrationReconciliation.BANK_DAY);
        PEER.summary = summaryOf(today, 0, "0.00", "0.00");
        assertTrue(compare(id, today).ok());
    }

    @Test
    void theHealthCheckSaysAlmostNothing() throws Exception {
        MockHttpServletResponse response = assertStatus(200,
                mvc.perform(get("/api/v1/health")).andReturn().getResponse());
        assertEquals("{\"status\":\"UP\",\"database\":\"UP\",\"integration\":\"ON\"}", response.getContentAsString());
    }
}
