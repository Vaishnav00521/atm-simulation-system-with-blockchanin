package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Off is the default: the feature is not there, and a payment queues nothing. */
class IntegrationSwitchTest extends ApiTestSupport {

    @Test
    void switchedOffEveryEndpointIsAsIfItWereNotThere() throws Exception {
        User user = newUser("100");
        assertEquals(404, send(user, get("/api/v1/integration/links")).getStatus());
        assertEquals(404, send(user, post("/api/v1/integration/links")
                .content("{\"scopes\":[\"TRANSACTIONS\"],\"consentVersion\":\"v\"}")).getStatus());
        assertEquals(404, send(user, get("/api/v1/integration/events")).getStatus());
        // Even a correctly signed call: there is nothing to answer it
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        long now = Instant.now().getEpochSecond();
        MockHttpServletResponse service = mvc.perform(post("/api/v1/service/links/redeem").content(body)
                .contentType("application/json").header("X-Service-Id", "cashflow").header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(IntegrationFlowTest.CASHFLOW_SECRET, "POST",
                        "/api/v1/service/links/redeem", null, now, body))).andReturn().getResponse();
        assertEquals(404, service.getStatus());
    }

    @Test
    void switchedOffAPaymentQueuesNothingEvenForAnExistingLink() {
        User user = newUser("100");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into integration_links (id, user_id, state, scopes, consent_version, connected_at)
                values (?, ?, 'CONNECTED', 'TRANSACTIONS', 'v', now())""", id, user.getId());
        pay(user, PaymentType.WITHDRAW, "10.00", null, newKey());
        assertEquals(0, jdbc.queryForObject("select count(*) from integration_outbox where link_id = ?",
                Integer.class, id));
    }

    @Test
    void theConfigTellsTheWebAppThatTheConnectionIsOff() throws Exception {
        assertEquals("false", body(send(newUser("10"), get("/api/config"))).path("controls").path("integration").toString());
    }

    @Test
    void healthSaysOffWithoutGivingAnythingAway() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/v1/health")).andReturn().getResponse();
        assertEquals(200, response.getStatus());
        assertEquals("{\"status\":\"UP\",\"database\":\"UP\",\"integration\":\"OFF\"}",
                response.getContentAsString());
    }
}
