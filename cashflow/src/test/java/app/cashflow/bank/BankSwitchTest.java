package app.cashflow.bank;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Off is the default: the feature is not there. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BankSwitchTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void switchedOffEveryEndpointIsAsIfItWereNotThere() throws Exception {
        String phone = "9" + (100_000_000 + ThreadLocalRandom.current().nextInt(900_000_000));
        String code = json.readTree(mvc.perform(post("/api/auth/code").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("phone", phone)))).andReturn().getResponse()
                .getContentAsString()).get("devCode").asText();
        String token = json.readTree(mvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("phone", phone, "code", code)))).andReturn().getResponse()
                .getContentAsString()).get("accessToken").asText();
        long business = json.readTree(mvc.perform(post("/api/businesses").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token)
                .content(json.writeValueAsBytes(Map.of("legalName", "Sharma Fabricators", "udyamNumber", "UDYAM-1",
                        "udyamCategory", "MICRO", "activity", "SERVICES")))).andReturn().getResponse()
                .getContentAsString()).get("id").asLong();

        assertThat(mvc.perform(get("/api/v1/businesses/" + business + "/bank-link")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/v1/businesses/" + business + "/bank-link")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"ABCD2345\"}")).andReturn().getResponse().getStatus()).isEqualTo(404);

        // Even a correctly signed call: there is nothing to answer it
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        long now = Instant.now().getEpochSecond();
        MockHttpServletResponse service = mvc.perform(post("/api/v1/service/events").content(body)
                .contentType("application/json").header("X-Service-Id", "bank").header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(BankLinkTest.BANK_SECRET, "POST",
                        "/api/v1/service/events", null, now, body))).andReturn().getResponse();
        assertThat(service.getStatus()).isEqualTo(404);
    }

    @Test
    void healthSaysOffWithoutGivingAnythingAway() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/v1/health")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString())
                .isEqualTo("{\"status\":\"UP\",\"database\":\"UP\",\"integration\":\"OFF\"}");
    }
}
