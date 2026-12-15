package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.support.AuthTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** New devices, repeated failed sign-ins, and what the audit log records. */
@ExtendWith(OutputCaptureExtension.class)
class SignInAlertAndAuditTest extends AuthTestSupport {

    private List<String> alerts(String username) {
        return jdbc.queryForList("""
                select f.kind from fraud_alerts f join users u on u.id = f.user_id
                where u.username = ? order by f.id""", String.class, username);
    }

    private int audited(String username, String action) {
        return jdbc.queryForObject("select count(*) from audit_log where username = ? and action = ?",
                Integer.class, username, action);
    }

    @Test
    void onlyAnUnfamiliarBrowserRaisesAnAlert() throws Exception {
        String username = newUsername();
        Browser own = registered(username);
        assertStatus(200, own.login(username, PASSWORD));
        assertEquals(List.of(), alerts(username), "the browser the account was made in is its own");

        Browser other = new Browser();
        assertStatus(200, other.login(username, PASSWORD));
        assertStatus(200, other.login(username, PASSWORD));

        assertEquals(List.of("NEW_DEVICE"), alerts(username));
        assertEquals(1, audited(username, "NEW_DEVICE"));
    }

    @Test
    void theDeviceCookieIsHiddenFromScriptsAndOnlyItsHashIsKept() throws Exception {
        String username = newUsername();
        Browser browser = new Browser();
        MockHttpServletResponse response = register(browser, username, PASSWORD, PASSWORD);

        String cookie = response.getHeaders("Set-Cookie").stream()
                .filter(header -> header.startsWith("atm_device=")).findFirst().orElseThrow();
        for (String attribute : new String[]{"HttpOnly", "SameSite=Strict", "Path=/api/auth", "Secure"}) {
            assertTrue(cookie.contains(attribute), attribute + " missing from " + cookie);
        }
        assertEquals(Tokens.hash(browser.deviceToken), jdbc.queryForObject("""
                select d.device_hash from known_devices d join users u on u.id = d.user_id
                where u.username = ?""", String.class, username));
    }

    @Test
    void fiveWrongPasswordsRaiseOneAlert() throws Exception {
        String username = newUsername();
        registered(username);
        Browser stranger = new Browser();
        for (int i = 0; i < 7; i++) {
            assertStatus(401, stranger.login(username, "not-the-password"));
        }
        assertEquals(List.of("REPEATED_FAILURES"), alerts(username));
        assertEquals(7, audited(username, "LOGIN_FAILED"));
    }

    @Test
    void aWrongPasswordBeforeASettingsChangeIsRecorded() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);

        assertStatus(403, browser.send(put("/api/auth/anti-phishing")
                .content(json.writeValueAsString(Map.of("phrase", "mine", "password", "wrong-password")))));
        assertStatus(403, browser.postJson("/api/auth/step-up", Map.of("password", "wrong-password")));
        assertStatus(403, browser.postJson("/api/totp/setup", Map.of("password", "wrong-password")));

        assertEquals(3, audited(username, "CONFIRMATION_FAILED"));
    }

    @Test
    void passwordsCodesAndTokensNeverReachTheLogOrTheAuditTrail(CapturedOutput output) throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        String wrong = "wrong-password-never-to-be-logged";
        browser.login(username, wrong);
        browser.postJson("/api/auth/step-up", Map.of("password", wrong));
        assertStatus(200, browser.login(username, PASSWORD));
        String firstRefresh = browser.refreshToken;
        assertStatus(200, browser.postJson("/api/auth/refresh", Map.of()));
        String secret = read(browser.postJson("/api/totp/setup", Map.of("password", PASSWORD))).get("secret").asText();

        List<String> secrets = List.of(PASSWORD, wrong, secret, firstRefresh, browser.refreshToken,
                browser.accessToken, browser.csrfToken, browser.deviceToken);
        List<String> written = new ArrayList<>(jdbc.queryForList(
                "select coalesce(detail, '') from audit_log", String.class));
        written.add(output.getAll());
        for (String text : written) {
            for (String value : secrets) {
                assertFalse(text.contains(value), "a secret was written out");
            }
        }
    }
}
