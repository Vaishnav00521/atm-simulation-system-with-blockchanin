package com.global.atm_blockchain.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.account.UserRepository;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Signing in through the API, the way a browser does. */
@SpringBootTest(properties = {"app.rate-limit.credentials-per-ip=1000", "app.rate-limit.passkeys-per-ip=1000",
        "app.rate-limit.precheck-per-ip=1000"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
public abstract class AuthTestSupport {

    public static final String PASSWORD = "correct-horse-battery";

    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected UserRepository users;
    @Autowired protected JdbcTemplate jdbc;

    /** Keeps what a browser keeps: an address, the access token and the cookies. */
    public final class Browser {
        public String address = nextAddress();
        public String accessToken;
        public String refreshToken;
        public String csrfToken;
        public String deviceToken;

        public MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
            String from = address;
            request.with(r -> {
                r.setRemoteAddr(from);
                return r;
            }).contentType(MediaType.APPLICATION_JSON);
            // What the web app does: repeat the readable cookie in a header
            if (csrfToken != null) {
                request.header("X-CSRF-Token", csrfToken);
            }
            if (accessToken != null) {
                request.header("Authorization", "Bearer " + accessToken);
            }
            if (refreshToken != null) {
                request.cookie(new Cookie("atm_refresh", refreshToken));
            }
            if (deviceToken != null) {
                request.cookie(new Cookie("atm_device", deviceToken));
            }
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            remember(response);
            return response;
        }

        public MockHttpServletResponse postJson(String path, Object body) throws Exception {
            return send(post(path).content(json.writeValueAsString(body)));
        }

        private void remember(MockHttpServletResponse response) throws Exception {
            Cookie device = response.getCookie("atm_device");
            if (device != null) {
                deviceToken = device.getValue();
            }
            Cookie csrf = response.getCookie("atm_csrf");
            if (csrf != null) {
                csrfToken = csrf.getValue().isEmpty() ? null : csrf.getValue();
            }
            Cookie cookie = response.getCookie("atm_refresh");
            if (cookie != null) {
                refreshToken = cookie.getValue().isEmpty() ? null : cookie.getValue();
            }
            if (response.getStatus() == 200 && response.getContentAsString().startsWith("{")) {
                JsonNode body = read(response);
                if (body.hasNonNull("token")) {
                    accessToken = body.get("token").asText();
                }
            }
        }

        public boolean isSignedIn() throws Exception {
            return send(get("/api/dashboard/metrics")).getStatus() == 200;
        }

        public MockHttpServletResponse login(String username, String password) throws Exception {
            return postJson("/api/auth/login", Map.of("username", username, "password", password));
        }

        public MockHttpServletResponse login(String username, String password, String field, String code) throws Exception {
            return postJson("/api/auth/login", Map.of("username", username, "password", password, field, code));
        }
    }

    public static String nextAddress() {
        int n = NEXT_IP.getAndIncrement();
        return "100.65." + (n / 250) + "." + (n % 250 + 1);
    }

    public static String newUsername() {
        return "u" + UUID.randomUUID().toString().substring(0, 12);
    }

    public MockHttpServletResponse register(Browser browser, String username, String password, String confirm)
            throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", password);
        body.put("confirmPassword", confirm);
        return browser.postJson("/api/auth/register", body);
    }

    /** Registers a software passkey, approving it with an earlier one where there is one. */
    public SoftwareAuthenticator addPasskey(Browser browser, SoftwareAuthenticator... existing) throws Exception {
        SoftwareAuthenticator authenticator = new SoftwareAuthenticator();
        MockHttpServletRequestBuilder start = post("/api/auth/webauthn/register/start")
                .content(json.writeValueAsString(Map.of("password", PASSWORD)));
        if (existing.length > 0) {
            start.header("X-Approval", approveWithPasskey(browser, existing[0], Map.of("type", "CHANGE_SECURITY")));
        }
        MockHttpServletResponse started = browser.send(start);
        assertStatus(200, started);
        JsonNode options = read(started);
        assertStatus(200, browser.postJson("/api/auth/webauthn/register/finish", Map.of(
                "ceremonyId", options.get("ceremonyId").asText(),
                "responseJson", authenticator.create(options), "label", "Test key")));
        return authenticator;
    }

    /** The whole approval ceremony; the result goes in the X-Approval header. */
    public String approveWithPasskey(Browser browser, SoftwareAuthenticator authenticator,
                                        Map<String, Object> terms) throws Exception {
        JsonNode options = read(browser.postJson("/api/approvals/passkey/start", terms));
        MockHttpServletResponse finished = browser.postJson("/api/approvals/passkey/finish", Map.of(
                "ceremonyId", options.get("ceremonyId").asText(), "responseJson", authenticator.get(options)));
        assertStatus(200, finished);
        return read(finished).get("approvalId").asText();
    }

    /** A new account, signed in on a new browser. */
    public Browser registered(String username) throws Exception {
        Browser browser = new Browser();
        assertStatus(200, register(browser, username, PASSWORD, PASSWORD));
        return browser;
    }

    public User user(String username) {
        return users.findByUsername(username).orElseThrow();
    }

    public JsonNode read(MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }

    public static void assertStatus(int expected, MockHttpServletResponse response) throws Exception {
        assertEquals(expected, response.getStatus(), response.getContentAsString());
    }
}
