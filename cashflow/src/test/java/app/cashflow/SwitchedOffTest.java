package app.cashflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Each feature that reads the owner's records has a switch; off, the app behaves as it did before it. */
@SpringBootTest(properties = {"app.features.payment-record=false", "app.features.forecast=false",
        "app.features.reminder-pass=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SwitchedOffTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private MvcResult send(MockHttpServletRequestBuilder request, Object body, String token) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request).andReturn();
    }

    private JsonNode read(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void theForecastIsGoneTheBuyersCarryNoRecordAndTheDashboardSaysSo() throws Exception {
        String phone = "9" + (100_000_000 + ThreadLocalRandom.current().nextInt(900_000_000));
        String ip = "10." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255) + ".1";
        String code = read(send(post("/api/auth/code").with(r -> {
            r.setRemoteAddr(ip);
            return r;
        }), Map.of("phone", phone), null)).get("devCode").asText();
        String token = read(send(post("/api/auth/verify"), Map.of("phone", phone, "code", code), null))
                .get("accessToken").asText();
        long b = read(send(post("/api/businesses"), Map.of("legalName", "Sharma Fabricators",
                "udyamCategory", "MICRO", "activity", "SERVICES"), token)).get("id").asLong();
        read(send(post("/api/businesses/" + b + "/buyers"), Map.of("name", "Mehta"), token));

        assertThat(send(get("/api/businesses/" + b + "/forecast"), null, token).getResponse().getStatus()).isEqualTo(404);
        JsonNode buyers = read(send(get("/api/businesses/" + b + "/buyers"), null, token));
        assertThat(buyers).hasSize(1);
        assertThat(buyers.get(0).has("paymentRecord")).isFalse();
        JsonNode features = read(send(get("/api/businesses/" + b + "/dashboard"), null, token)).get("features");
        assertThat(features.get("paymentRecord").asBoolean()).isFalse();
        assertThat(features.get("forecast").asBoolean()).isFalse();
        assertThat(features.get("reminderPass").asBoolean()).isFalse();
    }
}
