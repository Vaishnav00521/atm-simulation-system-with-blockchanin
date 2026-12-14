package com.global.atm_blockchain;

import com.global.atm_blockchain.account.AccountService;
import com.global.atm_blockchain.account.CurrencyCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Who may register, what a new account holds, the phrase check and failed logins. */
class RegistrationAndLoginTest extends AuthTestSupport {

    @Autowired private AccountService accounts;

    @Test
    void weakPasswordsAndOddNamesAreRefused() throws Exception {
        String name = newUsername();
        String[] passwords = {null, "", "short1!", "aaaaaaaaaaaaaaaa", "password123", "my-" + name + "-pass",
                "x".repeat(73)};
        for (String password : passwords) {
            MockHttpServletResponse response = register(new Browser(), name, password, password);
            assertStatus(400, response);
        }
        for (String username : new String[]{null, "ab", "x".repeat(33), "has space", "<script>"}) {
            assertStatus(400, register(new Browser(), username, PASSWORD, PASSWORD));
        }
        assertStatus(400, register(new Browser(), name, PASSWORD, PASSWORD + "x"));
        assertStatus(400, register(new Browser(), name, PASSWORD, null));
        assertTrue(users.findByUsername(name).isEmpty());
    }

    @Test
    void aTakenNameIsRefused() throws Exception {
        String name = newUsername();
        registered(name);
        assertStatus(400, register(new Browser(), name, PASSWORD, PASSWORD));
    }

    @Test
    void withoutTheDemoProfileNewAccountsAreEmpty() throws Exception {
        String name = newUsername();
        registered(name);

        for (CurrencyCode currency : CurrencyCode.values()) {
            assertEquals(0, BigDecimal.ZERO.compareTo(accounts.balance(user(name).getId(), currency)));
        }
    }

    @Test
    void thePrecheckDoesNotRevealWhetherAnAccountExists() throws Exception {
        String name = newUsername();
        String before = phrase(name);
        assertFalse(before.isBlank());
        assertEquals(before, phrase(name), "an unknown name always gets the same phrase");
        assertEquals(before, phrase(name.toUpperCase()));

        Browser browser = new Browser();
        MockHttpServletResponse registration = register(browser, name, PASSWORD, PASSWORD);

        assertEquals(before, phrase(name), "registering must not change the answer");
        assertEquals(before, read(registration).get("antiPhishingPhrase").asText());
    }

    @Test
    void theChosenPhraseIsShownBeforeThePassword() throws Exception {
        String name = newUsername();
        Browser browser = registered(name);

        assertStatus(200, browser.send(put("/api/auth/anti-phishing").content("{\"phrase\":\"blue heron\",\"password\":\"" + PASSWORD + "\"}")));

        assertEquals("blue heron", phrase(name));
        assertEquals("blue heron", read(browser.login(name, PASSWORD)).get("antiPhishingPhrase").asText());
    }

    @Test
    void wrongPasswordAndUnknownNameLookTheSame() throws Exception {
        String name = newUsername();
        registered(name);

        MockHttpServletResponse wrong = new Browser().login(name, "not-the-password");
        MockHttpServletResponse unknown = new Browser().login(newUsername(), "not-the-password");

        assertStatus(401, wrong);
        assertStatus(401, unknown);
        assertEquals(read(wrong).get("message"), read(unknown).get("message"));
        assertStatus(401, new Browser().login(name, "x".repeat(500)));
    }

    @Test
    void anAccountLocksAfterTenFailuresFromAnywhere() throws Exception {
        String name = newUsername();
        registered(name);
        String other = newUsername();
        registered(other);

        for (int i = 0; i < 10; i++) {
            assertStatus(401, new Browser().login(name, "guess-number-" + i));
        }
        assertStatus(429, new Browser().login(name, PASSWORD));
        assertStatus(429, new Browser().login(name.toUpperCase(), PASSWORD));
        assertStatus(200, new Browser().login(other, PASSWORD));
    }

    @Test
    void successfulLoginsDoNotCountTowardsTheLock() throws Exception {
        String name = newUsername();
        registered(name);

        for (int i = 0; i < 15; i++) {
            assertStatus(200, new Browser().login(name, PASSWORD));
        }
    }

    private String phrase(String username) throws Exception {
        MockHttpServletResponse response = new Browser()
                .postJson("/api/auth/precheck", Map.of("username", username));
        assertStatus(200, response);
        return read(response).get("antiPhishingPhrase").asText();
    }
}
