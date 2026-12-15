package app.cashflow.bank;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** On but with no secrets: the service still runs, the connection stays idle and says so. */
@SpringBootTest(properties = {"app.integration.enabled=true", "app.integration.bank-service-url=http://127.0.0.1:1"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BankMisconfiguredTest {

    @Autowired MockMvc mvc;

    @Test
    void itStaysIdleAndTheHealthCheckSaysMisconfigured() throws Exception {
        MockHttpServletResponse health = mvc.perform(get("/api/v1/health")).andReturn().getResponse();
        assertThat(health.getContentAsString())
                .isEqualTo("{\"status\":\"UP\",\"database\":\"UP\",\"integration\":\"MISCONFIGURED\"}");
        MockHttpServletResponse service = mvc.perform(post("/api/v1/service/events").content("{}")
                .contentType("application/json")).andReturn().getResponse();
        assertThat(service.getStatus()).isEqualTo(503);
    }
}
