package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** On but with no secrets: the bank still runs, the connection stays idle and says so. */
@SpringBootTest(properties = {"app.integration.enabled=true",
        "app.integration.cashflow-service-url=http://127.0.0.1:1"})
class IntegrationMisconfiguredTest extends ApiTestSupport {

    @Autowired private OutboxDispatcher dispatcher;

    @Test
    void itStaysIdleAndTheHealthCheckSaysMisconfigured() throws Exception {
        User user = newUser("100");
        assertEquals("{\"status\":\"UP\",\"database\":\"UP\",\"integration\":\"MISCONFIGURED\"}",
                mvc.perform(get("/api/v1/health")).andReturn().getResponse().getContentAsString());
        assertEquals(503, send(user, post("/api/v1/integration/links")
                .content("{\"scopes\":[\"TRANSACTIONS\"],\"consentVersion\":\"v\"}")).getStatus());
        MockHttpServletResponse service = mvc.perform(post("/api/v1/service/links/redeem").content("{}")
                .contentType("application/json")).andReturn().getResponse();
        assertEquals(503, service.getStatus());
        assertEquals(0, dispatcher.runOnce());
    }
}
