package com.global.atm_blockchain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Helpers for tests that call the API as a logged-in user. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
abstract class ApiTestSupport extends LedgerTestSupport {

    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @Autowired protected MockMvc mvc;
    @Autowired protected SessionService sessions;
    @Autowired protected ObjectMapper json;
    @Autowired protected Approvals approvals;

    /** Sends as the user, each time from a new address so the rate limit stays out of the way. */
    protected MockHttpServletResponse send(User user, MockHttpServletRequestBuilder request) throws Exception {
        int n = NEXT_IP.getAndIncrement();
        String address = "100.64." + (n / 250) + "." + (n % 250 + 1);
        return mvc.perform(request
                .with(r -> {
                    r.setRemoteAddr(address);
                    return r;
                })
                .header("Authorization", Bearer.of(sessions, user, address))
                .contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse();
    }

    protected MockHttpServletResponse payment(User user, String path, String key, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/payments/" + path).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        if (!path.equals("deposit")) {
            approve(user, request, path.equals("transfer") ? "TRANSFER" : "WITHDRAW", body);
        }
        return send(user, request);
    }

    /** Creates a schedule, approved as the person would approve it. */
    protected MockHttpServletResponse schedule(User user, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/schedules").content(body);
        JsonNode asked = parsed(body);
        if (asked != null && !"DEPOSIT".equals(asked.path("type").asText())) {
            approve(user, request, asked.path("type").asText(), body);
        }
        return send(user, request);
    }

    /*
     * Attaches an approval of what the body asks for, made directly: ApprovalTest covers how one is
     * earned. A body that could never be approved goes without, and is refused for its own reason.
     */
    private void approve(User user, MockHttpServletRequestBuilder request, String type, String body) {
        JsonNode asked = parsed(body);
        if (asked == null) {
            return;
        }
        String recipient = asked.hasNonNull("recipient") ? asked.get("recipient").asText()
                : asked.path("targetAddress").asText(null);
        String cron = asked.path("cronExpression").asText(null);
        try {
            Approvals.Terms terms = approvals.terms(type, asked.path("amount").decimalValue(), recipient, cron);
            request.header("X-Approval",
                    approvals.grant(user, terms, Approvals.Method.TOTP, "test").approvalId().toString());
        } catch (ApiException cannotBeApproved) {
            // left to the request to report
        }
    }

    private JsonNode parsed(String body) {
        try {
            return json.readTree(body);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    protected static String money(String amount) {
        return "{\"amount\":" + amount + "}";
    }

    protected static String transferTo(User recipient, String amount) {
        return "{\"amount\":" + amount + ",\"recipient\":\"" + recipient.getUsername() + "\"}";
    }

    protected static void assertAmount(String expected, JsonNode actual) {
        assertTrue(actual.isNumber() && new BigDecimal(expected).compareTo(actual.decimalValue()) == 0,
                "expected " + expected + " but was " + actual);
    }

    protected JsonNode body(MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }

    protected JsonNode history(User user, String query) throws Exception {
        MockHttpServletResponse response = send(user, get("/api/transactions" + query));
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return body(response);
    }
}
