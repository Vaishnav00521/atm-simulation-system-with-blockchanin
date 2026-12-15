package app.cashflow;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = {"app.limits.per-ip=20", "app.limits.public-per-ip=3", "app.limits.auth-per-ip=4"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RequestLimitsTest {

    @Autowired MockMvc mvc;

    private int status(MockHttpServletRequestBuilder request, String from) throws Exception {
        return mvc.perform(request.with(r -> {
            r.setRemoteAddr(from);
            return r;
        }).contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse().getStatus();
    }

    @Test
    void guessingPaymentLinksIsSlowedDown() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(status(get("/api/public/pay/nothing" + i), "203.0.113.1")).isEqualTo(404);
        }
        assertThat(status(get("/api/public/pay/nothing"), "203.0.113.1")).isEqualTo(429);
    }

    @Test
    void signInRequestsHaveASmallerLimit() throws Exception {
        for (int i = 0; i < 4; i++) {
            assertThat(status(post("/api/auth/refresh"), "203.0.113.2")).isEqualTo(401);
        }
        assertThat(status(post("/api/auth/refresh"), "203.0.113.2")).isEqualTo(429);
    }

    @Test
    void everythingElseIsLimitedEvenWithoutSigningInAndIpv6CountsByNetwork() throws Exception {
        for (int i = 1; i <= 20; i++) {
            assertThat(status(get("/api/businesses"), "2001:db8:9:9::" + i)).isEqualTo(401);
        }
        assertThat(status(get("/api/businesses"), "2001:db8:9:9:abcd::1")).isEqualTo(429);
    }
}
