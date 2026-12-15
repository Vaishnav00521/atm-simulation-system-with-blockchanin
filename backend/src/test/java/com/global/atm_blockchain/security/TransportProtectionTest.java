package com.global.atm_blockchain.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.config.HttpsOnlyFilter;
import com.global.atm_blockchain.config.OriginPolicy;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.AuthProperties;
import com.global.atm_blockchain.config.properties.WebAuthnProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** HTTPS only, exact origins, and the headers the web host is told to send. */
class TransportProtectionTest {

    private static AppProperties app(boolean requireSecrets, String... origins) {
        return new AppProperties(new AppProperties.Cors(List.of(origins)),
                new AppProperties.Features(false, false), new AppProperties.Security(requireSecrets),
                new AppProperties.Network(List.of(), ""));
    }

    private static OriginPolicy policy(boolean secureCookie, String origin) {
        AuthProperties auth = new AuthProperties(null, null, null, null, false, null, "",
                new AuthProperties.Cookie(secureCookie, "Strict", false));
        return new OriginPolicy(app(true, origin),
                new WebAuthnProperties("app.example.com", "ATM", List.of("https://app.example.com")), auth);
    }

    private static int status(boolean required, String path, String forwardedAs) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        if (forwardedAs != null) {
            request.addHeader("X-Forwarded-Proto", forwardedAs);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        new HttpsOnlyFilter(app(required), new ObjectMapper()).doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void plainHttpIsRefusedInProduction() throws Exception {
        assertEquals(403, status(true, "/api/config", "http"));
        assertEquals(200, status(true, "/api/config", "https"));
        assertEquals(200, status(true, "/api/config", null), "no proxy in front, as on this machine");
        assertEquals(200, status(true, "/", "http"), "the host's health check");
        assertEquals(200, status(false, "/api/config", "http"));
    }

    @Test
    void onlyExactHttpsOriginsAreAccepted() {
        policy(true, "https://app.example.com");
        policy(true, "https://app.example.com:8443");
        policy(false, "http://localhost:5173");

        for (String refused : new String[]{"*", "https://*.example.com", "http://app.example.com",
                "https://app.example.com/", "https://app.example.com/atm", "app.example.com"}) {
            assertThrows(IllegalStateException.class, () -> policy(true, refused), refused);
        }
        assertThrows(IllegalStateException.class, () -> policy(false, "https://app.example.com"),
                "a cookie without Secure is only for this machine");
    }

    @Test
    void bothDeploymentFilesSendTheSecurityHeaders() throws Exception {
        ObjectMapper json = new ObjectMapper();
        JsonNode root = json.readTree(new File("../vercel.json")).get("routes");
        JsonNode inFolder = json.readTree(new File("../frontend/vercel.json")).get("routes");
        assertEquals(root, inFolder, "the two must not drift apart");

        JsonNode headers = root.get(0).get("headers");
        assertEquals("/(.*)", root.get(0).get("src").asText());
        assertTrue(headers.get("Strict-Transport-Security").asText().contains("max-age=31536000"));
        assertEquals("nosniff", headers.get("X-Content-Type-Options").asText());
        assertEquals("DENY", headers.get("X-Frame-Options").asText());
        assertEquals("no-referrer", headers.get("Referrer-Policy").asText());
        assertEquals("same-origin", headers.get("Cross-Origin-Opener-Policy").asText());
        assertTrue(headers.get("Permissions-Policy").asText().contains("camera=()"));
        String policy = headers.get("Content-Security-Policy").asText();
        for (String rule : new String[]{"default-src 'self'", "script-src 'self';", "frame-ancestors 'none'",
                "object-src 'none'", "upgrade-insecure-requests"}) {
            assertTrue(policy.contains(rule), rule + " missing from " + policy);
        }
        assertFalse(policy.contains("*"), policy);
    }
}
