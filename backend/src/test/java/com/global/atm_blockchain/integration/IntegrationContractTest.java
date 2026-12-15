package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The contract in docs/openapi/integration-v1.yaml against the bank: the endpoints it names are the endpoints
 * the bank has, what the bank sends is what the file says an event is, and what it answers, success or
 * refusal, is what the file says it answers. A change to either side that the other does not follow fails here.
 */
@SpringBootTest(properties = {
        "app.integration.enabled=true",
        "app.integration.bank-to-cashflow-secret=" + IntegrationFlowTest.BANK_SECRET,
        "app.integration.cashflow-to-bank-secret=" + IntegrationFlowTest.CASHFLOW_SECRET})
class IntegrationContractTest extends ApiTestSupport {

    private static final FakeCashflow PEER;
    private static OpenApiContract contract;

    static {
        try {
            PEER = new FakeCashflow(IntegrationFlowTest.BANK_SECRET);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void peerAddress(DynamicPropertyRegistry registry) {
        registry.add("app.integration.cashflow-service-url", PEER::url);
    }

    @BeforeAll
    static void readTheFile() throws IOException {
        contract = OpenApiContract.load();
    }

    @AfterAll
    static void stopPeer() {
        PEER.stop();
    }

    @Autowired private OutboxDispatcher dispatcher;
    @Autowired private RequestMappingHandlerMapping mappings;

    @BeforeEach
    void freshPeer() {
        PEER.reset();
        jdbc.update("update integration_outbox set status = 'DROPPED' where status = 'PENDING'");
    }

    // ---- the checker itself: it has to be able to say no --------------------------------------------

    @Test
    void theCheckerRefusesWhatTheFileForbids() throws Exception {
        JsonNode good = json.readTree("""
                {"eventId":"%s","linkId":"%s","type":"transaction.completed","occurredAt":"2026-12-15T10:00:00Z",
                 "sequence":1,"data":{"kind":"DEPOSIT","amount":"10.00","currency":"INR"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()));
        assertEquals(List.of(), contract.validate("Event", good));

        assertFalse(contract.validate("Event", with(good, "{\"extra\":1}")).isEmpty(), "an unlisted field");
        assertFalse(contract.validate("Event", with(good, "{\"data\":{\"kind\":\"DEPOSIT\",\"amount\":10.0,"
                + "\"currency\":\"INR\"}}")).isEmpty(), "an amount that is a number");
        assertFalse(contract.validate("Event", with(good, "{\"data\":{\"kind\":\"GIFT\",\"amount\":\"10.00\","
                + "\"currency\":\"INR\"}}")).isEmpty(), "a kind that does not exist");
        assertFalse(contract.validate("Event", with(good, "{\"eventId\":\"nope\"}")).isEmpty(), "an id that is no uuid");
        assertFalse(contract.validate("Event", with(good, "{\"data\":{\"kind\":\"DEPOSIT\",\"amount\":\"10\","
                + "\"currency\":\"INR\"}}")).isEmpty(), "an amount with no cents");
        assertFalse(contract.validate("Event", json.createObjectNode()).isEmpty(), "missing fields");
    }

    private JsonNode with(JsonNode base, String changes) throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode copy = base.deepCopy();
        copy.setAll((com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(changes));
        return copy;
    }

    // ---- the same endpoints on both sides ---------------------------------------------------------

    @Test
    void theFileAndTheBankNameTheSameEndpoints() {
        Set<String> documented = new TreeSet<>(contract.operations(Set.of("bank", "service-bank", "health")));
        Set<String> served = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mappings.getHandlerMethods().entrySet()) {
            Set<String> patterns = entry.getKey().getPathPatternsCondition() == null ? Set.of()
                    : entry.getKey().getPathPatternsCondition().getPatternValues();
            for (String pattern : patterns) {
                if (pattern.startsWith("/api/v1/")) {
                    entry.getKey().getMethodsCondition().getMethods()
                            .forEach(method -> served.add(method.name() + " " + OpenApiContract.normalise(pattern)));
                }
            }
        }
        assertEquals(documented, served, "documented (left) and served by the bank (right) must be the same");
    }

    // ---- what the bank sends ---------------------------------------------------------------------

    @Test
    void anEventTheBankSendsIsAnEventAsTheFileDescribesIt() throws Exception {
        User sharing = newNamedUser("ctr" + UUID.randomUUID().toString().substring(0, 8), "0");
        connect(sharing, "[\"TRANSACTIONS\",\"BALANCE\"]");
        pay(sharing, PaymentType.DEPOSIT, "100.00", null, newKey());
        pay(sharing, PaymentType.WITHDRAW, "30.00", null, newKey());
        User plain = newNamedUser("ctr" + UUID.randomUUID().toString().substring(0, 8), "0");
        connect(plain, "[\"TRANSACTIONS\"]");
        pay(plain, PaymentType.DEPOSIT, "5.00", null, newKey());

        assertEquals(3, dispatcher.runOnce());

        List<FakeCashflow.Seen> sent = PEER.to("/api/v1/service/events");
        assertEquals(3, sent.size());
        boolean sawBalance = false;
        for (FakeCashflow.Seen seen : sent) {
            JsonNode event = json.readTree(seen.body());
            assertEquals(List.of(), contract.validate("Event", event), seen.body());
            sawBalance |= event.path("data").has("balanceAfter");
        }
        assertTrue(sawBalance, "one of the people shared their balance, so one event carries it");
    }

    // ---- what the bank answers -------------------------------------------------------------------

    @Test
    void everyAnswerOfTheBankIsOneTheFileDocuments() throws Exception {
        User user = newNamedUser("ctr" + UUID.randomUUID().toString().substring(0, 8), "0");
        User other = newNamedUser("ctr" + UUID.randomUUID().toString().substring(0, 8), "0");

        answer(null, "GET", "/api/v1/health", "/api/v1/health", null, null, 200);

        // Consent: refused without an approval, then made
        answer(user, "POST", "/api/v1/integration/links", "/api/v1/integration/links", null,
                "{\"scopes\":[\"TRANSACTIONS\"],\"consentVersion\":\"2026-12\"}", 403);
        JsonNode made = answer(user, "POST", "/api/v1/integration/links", "/api/v1/integration/links",
                approval(user), "{\"scopes\":[\"TRANSACTIONS\"],\"consentVersion\":\"2026-12\"}", 201);
        String link = made.path("linkId").asText();
        String linkPath = "/api/v1/integration/links/" + link;
        String linkSpec = "/api/v1/integration/links/{linkId}";

        // Entering the code in the other service
        answerSigned("POST", "/api/v1/service/links/redeem", "/api/v1/service/links/redeem",
                "{\"code\":\"" + made.path("code").asText() + "\",\"businessId\":7}", 200);
        answerSigned("POST", "/api/v1/service/links/redeem", "/api/v1/service/links/redeem",
                "{\"code\":\"ABCD2345\",\"businessId\":7}", 404);

        answer(user, "GET", "/api/v1/integration/links", "/api/v1/integration/links", null, null, 200);
        answer(user, "GET", linkSpec, linkPath, null, null, 200);
        answer(other, "GET", linkSpec, linkPath, null, null, 404);
        answer(user, "PATCH", linkSpec, linkPath, null, "{\"paused\":true}", 200);
        answer(user, "PATCH", linkSpec, linkPath, null, "{\"paused\":false}", 200);

        pay(user, PaymentType.DEPOSIT, "10.00", null, newKey());
        answer(user, "GET", "/api/v1/integration/events", "/api/v1/integration/events?linkId=" + link, null, null, 200);
        String eventId = jdbc.queryForObject("select event_id::text from integration_outbox where link_id = ?::uuid",
                String.class, link);
        answer(user, "POST", "/api/v1/integration/events/{eventId}/retry",
                "/api/v1/integration/events/" + eventId + "/retry", null, null, 409);
        answer(other, "POST", "/api/v1/integration/events/{eventId}/retry",
                "/api/v1/integration/events/" + eventId + "/retry", null, null, 404);
        answer(user, "GET", "/api/v1/integration/summary", "/api/v1/integration/summary?linkId=" + link, null, null, 200);

        answer(user, "DELETE", linkSpec, linkPath, null, null, 204);
        answer(user, "GET", linkSpec, linkPath, null, null, 200);

        // Service calls the bank refuses
        answerUnsigned("POST", "/api/v1/service/links/redeem", "{\"code\":\"ABCD2345\",\"businessId\":7}", 401);
        answerUnsigned("POST", "/api/v1/service/links/{linkId}/disconnect", "", 401, "/api/v1/service/links/" + link + "/disconnect");
    }

    // ---- helpers --------------------------------------------------------------------------------------

    private String approval(User user) {
        return approvals.grant(user, Approvals.Terms.SECURITY_CHANGE, Approvals.Method.TOTP, "test")
                .approvalId().toString();
    }

    private void connect(User user, String scopes) throws Exception {
        JsonNode made = answer(user, "POST", "/api/v1/integration/links", "/api/v1/integration/links", approval(user),
                "{\"scopes\":" + scopes + ",\"consentVersion\":\"2026-12\"}", 201);
        answerSigned("POST", "/api/v1/service/links/redeem", "/api/v1/service/links/redeem",
                "{\"code\":\"" + made.path("code").asText() + "\",\"businessId\":7}", 200);
    }

    /** Makes the call, checks the status, and checks the body against what the file says for that status. */
    private JsonNode answer(User user, String method, String specPath, String path, String approval, String content,
                            int expected) throws Exception {
        String query = path.contains("?") ? path.substring(path.indexOf('?') + 1) : null;
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method),
                path.contains("?") ? path.substring(0, path.indexOf('?')) : path);
        if (query != null) {
            for (String pair : query.split("&")) {
                String[] parts = pair.split("=", 2);
                builder.queryParam(parts[0], parts[1]);
            }
        }
        if (approval != null) {
            builder.header("X-Approval", approval);
        }
        if (content != null) {
            builder.content(content).contentType("application/json");
        }
        MockHttpServletResponse response = user == null ? mvc.perform(builder).andReturn().getResponse()
                : send(user, builder);
        return checked(method, specPath, response, expected);
    }

    private JsonNode answerSigned(String method, String specPath, String path, String content, int expected)
            throws Exception {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        long now = Instant.now().getEpochSecond();
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path)
                .header("X-Service-Id", "cashflow").header("X-Key-Id", "1").header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(IntegrationFlowTest.CASHFLOW_SECRET, method, path, null,
                        now, bytes))
                .contentType("application/json").content(bytes);
        return checked(method, specPath, mvc.perform(builder).andReturn().getResponse(), expected);
    }

    private void answerUnsigned(String method, String specPath, String content, int expected) throws Exception {
        answerUnsigned(method, specPath, content, expected, specPath);
    }

    private void answerUnsigned(String method, String specPath, String content, int expected, String path)
            throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path)
                .contentType("application/json").content(content);
        checked(method, specPath, mvc.perform(builder).andReturn().getResponse(), expected);
    }

    private JsonNode checked(String method, String specPath, MockHttpServletResponse response, int expected)
            throws Exception {
        String where = method + " " + specPath + " -> " + response.getStatus() + " " + response.getContentAsString();
        assertEquals(expected, response.getStatus(), where);
        assertNotNull(contract.answer(method, specPath, expected), "the file does not document this status: " + where);
        Map<String, Object> schema = contract.answerSchema(method, specPath, expected);
        String text = response.getContentAsString();
        if (schema == null) {
            assertTrue(text.isEmpty(), "the file says there is no body: " + where);
            return null;
        }
        JsonNode body = json.readTree(text);
        assertEquals(List.of(), contract.validate(schema, body), where);
        return body;
    }
}
