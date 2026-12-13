package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.auth.SessionService;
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
        return send(user, request);
    }

    protected static String money(String amount, String currency) {
        return "{\"amount\":" + amount + ",\"currency\":\"" + currency + "\"}";
    }

    protected static String transferTo(User recipient, String amount, String currency) {
        return "{\"amount\":" + amount + ",\"currency\":\"" + currency + "\",\"recipient\":\""
                + recipient.getUsername() + "\"}";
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
