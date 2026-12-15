package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.support.AuthTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.warrenstrange.googleauth.GoogleAuthenticator;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class TwoFactorTest extends AuthTestSupport {

    private final GoogleAuthenticator authenticator = new GoogleAuthenticator();

    private record Enabled(String username, Browser browser, String secret, List<String> recoveryCodes) {}

    private Enabled enable() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        MockHttpServletResponse setup = browser.postJson("/api/totp/setup", Map.of("password", PASSWORD));
        assertStatus(200, setup);
        String secret = read(setup).get("secret").asText();

        MockHttpServletResponse verified = browser.postJson("/api/totp/verify-setup", Map.of("code", code(secret)));

        assertStatus(200, verified);
        List<String> codes = new ArrayList<>();
        read(verified).get("recoveryCodes").forEach(node -> codes.add(node.asText()));
        return new Enabled(username, browser, secret, codes);
    }

    /** The code an authenticator app shows now. */
    private String code(String secret) {
        return String.format("%06d", authenticator.getTotpPassword(secret));
    }

    /** Stands for waiting half a minute: the next code is one the server has not seen. */
    private void newTimeStep(String username) {
        jdbc.update("update users set totp_last_step = null where username = ?", username);
    }

    @Test
    void setupNeedsThePasswordAndACorrectCodeSwitchesItOn() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        assertStatus(403, browser.postJson("/api/totp/setup", Map.of("password", "wrong-password")));
        assertStatus(400, browser.postJson("/api/totp/verify-setup", Map.of("code", "123456")));
        assertNull(user(username).getTotpSecret());

        Enabled enabled = enable();

        assertTrue(user(enabled.username).getTotpEnabled());
        assertEquals(10, enabled.recoveryCodes.size());
        assertEquals(10, enabled.recoveryCodes.stream().distinct().count());
        JsonNode status = read(enabled.browser.send(get("/api/totp/status")));
        assertTrue(status.get("enabled").asBoolean());
        assertEquals(10, status.get("recoveryCodesLeft").asInt());
    }

    @Test
    void enabledTwoFactorCannotBeReplaced() throws Exception {
        Enabled enabled = enable();

        assertStatus(409, enabled.browser.postJson("/api/totp/setup", Map.of("password", PASSWORD)));

        assertEquals(enabled.secret, user(enabled.username).getTotpSecret());
        assertTrue(user(enabled.username).getTotpEnabled());
    }

    @Test
    void loginAsksForACodeAndAcceptsEachCodeOnce() throws Exception {
        Enabled enabled = enable();
        newTimeStep(enabled.username);

        MockHttpServletResponse passwordOnly = new Browser().login(enabled.username, PASSWORD);
        assertStatus(202, passwordOnly);
        assertNull(passwordOnly.getHeader("Set-Cookie"));
        assertFalse(passwordOnly.getContentAsString().contains("token"));

        String code = code(enabled.secret);
        assertStatus(200, new Browser().login(enabled.username, PASSWORD, "totpCode", code));
        assertStatus(401, new Browser().login(enabled.username, PASSWORD, "totpCode", code));
        assertStatus(401, new Browser().login(enabled.username, PASSWORD, "totpCode", "abc"));
    }

    @Test
    void aRecoveryCodeWorksOnce() throws Exception {
        Enabled enabled = enable();
        String recovery = enabled.recoveryCodes.get(0);

        // Typed in capitals and without dashes
        assertStatus(200, new Browser().login(enabled.username, PASSWORD, "recoveryCode",
                recovery.toUpperCase().replace("-", "")));
        assertStatus(401, new Browser().login(enabled.username, PASSWORD, "recoveryCode", recovery));
        assertStatus(200, new Browser().login(enabled.username, PASSWORD, "recoveryCode",
                enabled.recoveryCodes.get(1)));
    }

    @Test
    void newRecoveryCodesReplaceTheOldOnes() throws Exception {
        Enabled enabled = enable();
        newTimeStep(enabled.username);

        MockHttpServletResponse response = enabled.browser.postJson("/api/totp/recovery-codes",
                Map.of("password", PASSWORD, "code", code(enabled.secret)));

        assertStatus(200, response);
        String fresh = read(response).get("recoveryCodes").get(0).asText();
        assertStatus(401, new Browser().login(enabled.username, PASSWORD, "recoveryCode",
                enabled.recoveryCodes.get(0)));
        assertStatus(200, new Browser().login(enabled.username, PASSWORD, "recoveryCode", fresh));
    }

    @Test
    void switchingOffNeedsThePasswordAndACode() throws Exception {
        Enabled enabled = enable();
        newTimeStep(enabled.username);
        Browser browser = enabled.browser;

        assertStatus(403, browser.postJson("/api/totp/disable",
                Map.of("password", "wrong-password", "code", code(enabled.secret))));
        assertStatus(403, browser.postJson("/api/totp/disable", Map.of("password", PASSWORD, "code", "000000x")));
        assertStatus(403, browser.postJson("/api/totp/disable", Map.of("password", PASSWORD)));
        assertTrue(user(enabled.username).getTotpEnabled());

        assertStatus(200, browser.postJson("/api/totp/disable",
                Map.of("password", PASSWORD, "code", code(enabled.secret))));

        assertFalse(user(enabled.username).getTotpEnabled());
        assertNull(user(enabled.username).getTotpSecret());
        assertStatus(200, new Browser().login(enabled.username, PASSWORD));
        assertEquals(0, jdbc.queryForObject("select count(*) from totp_recovery_codes where user_id = ?",
                Integer.class, user(enabled.username).getId()));
        // And it can be set up again
        assertStatus(200, browser.postJson("/api/totp/setup", Map.of("password", PASSWORD)));
    }

    @Test
    void aRecoveryCodeSwitchesItOffWhenThePhoneIsGone() throws Exception {
        Enabled enabled = enable();

        assertStatus(200, enabled.browser.postJson("/api/totp/disable",
                Map.of("password", PASSWORD, "code", enabled.recoveryCodes.get(3))));

        assertFalse(user(enabled.username).getTotpEnabled());
    }

    @Test
    void guessingCodesIsCutOff() throws Exception {
        Enabled enabled = enable();

        for (int i = 0; i < 5; i++) {
            assertStatus(403, enabled.browser.postJson("/api/totp/disable",
                    Map.of("password", PASSWORD, "code", "not-a-code")));
        }
        assertStatus(429, enabled.browser.postJson("/api/totp/disable",
                Map.of("password", PASSWORD, "code", code(enabled.secret))));
        assertTrue(user(enabled.username).getTotpEnabled());
    }
}
