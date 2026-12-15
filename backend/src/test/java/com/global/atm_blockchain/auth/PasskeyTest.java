package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.support.AuthTestSupport;
import com.global.atm_blockchain.support.SoftwareAuthenticator;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The whole passkey ceremony, with a software authenticator in place of the browser. */
class PasskeyTest extends AuthTestSupport {

    private static final String REGISTER = "/api/auth/webauthn/register/";
    private static final String SIGN_IN = "/api/auth/webauthn/authenticate/";

    private JsonNode startRegistration(Browser browser) throws Exception {
        MockHttpServletResponse start = browser.postJson(REGISTER + "start", Map.of("password", PASSWORD));
        assertStatus(200, start);
        return read(start);
    }

    private MockHttpServletResponse finishRegistration(Browser browser, JsonNode options,
                                                       SoftwareAuthenticator authenticator) throws Exception {
        return browser.postJson(REGISTER + "finish", Map.of("ceremonyId", options.get("ceremonyId").asText(),
                "responseJson", authenticator.create(options), "label", "Test key"));
    }

    private JsonNode startSignIn(Browser browser, String username) throws Exception {
        MockHttpServletResponse start = browser.postJson(SIGN_IN + "start", Map.of("username", username));
        assertStatus(200, start);
        return read(start);
    }

    private MockHttpServletResponse signIn(Browser browser, String username, SoftwareAuthenticator authenticator)
            throws Exception {
        JsonNode options = startSignIn(browser, username);
        return browser.postJson(SIGN_IN + "finish", Map.of("ceremonyId", options.get("ceremonyId").asText(),
                "responseJson", authenticator.get(options)));
    }

    @Test
    void aRegisteredPasskeySignsIn() throws Exception {
        String username = newUsername();
        SoftwareAuthenticator authenticator = addPasskey(registered(username));
        Browser browser = new Browser();

        MockHttpServletResponse response = signIn(browser, username, authenticator);

        assertStatus(200, response);
        assertEquals(username, read(response).get("username").asText());
        assertNotNull(browser.refreshToken);
        assertTrue(browser.isSignedIn());
    }

    @Test
    void aUserMayHaveSeveralPasskeys() throws Exception {
        String username = newUsername();
        Browser owner = registered(username);
        SoftwareAuthenticator laptop = addPasskey(owner);
        SoftwareAuthenticator phone = addPasskey(owner, laptop);

        assertStatus(200, signIn(new Browser(), username, laptop));
        assertStatus(200, signIn(new Browser(), username, phone));
        assertEquals(2, read(owner.send(get("/api/auth/webauthn/credentials"))).size());
        // The next registration tells the browser which ones it already has
        String approval = approveWithPasskey(owner, laptop, Map.of("type", "CHANGE_SECURITY"));
        MockHttpServletResponse next = owner.send(post(REGISTER + "start").header("X-Approval", approval)
                .content(json.writeValueAsString(Map.of("password", PASSWORD))));
        assertEquals(2, read(next).at("/publicKey/excludeCredentials").size());
    }

    @Test
    void theSamePasskeyCannotBeRegisteredTwice() throws Exception {
        SoftwareAuthenticator authenticator = addPasskey(registered(newUsername()));
        Browser someoneElse = registered(newUsername());

        assertStatus(400, finishRegistration(someoneElse, startRegistration(someoneElse), authenticator));
    }

    @Test
    void addingAPasskeyNeedsThePasswordAndBelongsToTheCaller() throws Exception {
        String victim = newUsername();
        registered(victim);
        Browser attacker = registered(newUsername());
        assertStatus(403, attacker.postJson(REGISTER + "start", Map.of("password", "wrong-password")));

        MockHttpServletResponse start = attacker.postJson(REGISTER + "start",
                Map.of("password", PASSWORD, "username", victim));

        assertNotEquals(victim, read(start).at("/publicKey/user/name").asText());
    }

    @Test
    void aCeremonyBelongsToTheUserWhoStartedIt() throws Exception {
        Browser first = registered(newUsername());
        Browser second = registered(newUsername());

        assertStatus(400, finishRegistration(second, startRegistration(first), new SoftwareAuthenticator()));
    }

    @Test
    void anotherWebsiteCannotUseThePasskey() throws Exception {
        String username = newUsername();
        Browser owner = registered(username);
        SoftwareAuthenticator authenticator = addPasskey(owner);
        String realOrigin = authenticator.origin;

        authenticator.origin = "http://localhost:6666";
        assertStatus(401, signIn(new Browser(), username, authenticator));
        authenticator.origin = "https://evil.example";
        assertStatus(401, signIn(new Browser(), username, authenticator));

        SoftwareAuthenticator other = new SoftwareAuthenticator();
        other.origin = "https://evil.example";
        authenticator.origin = realOrigin;
        String approval = approveWithPasskey(owner, authenticator, Map.of("type", "CHANGE_SECURITY"));
        JsonNode another = read(owner.send(post(REGISTER + "start").header("X-Approval", approval)
                .content(json.writeValueAsString(Map.of("password", PASSWORD)))));
        assertStatus(400, finishRegistration(owner, another, other));
    }

    @Test
    void theAuthenticatorMustVerifyThePerson() throws Exception {
        String username = newUsername();
        SoftwareAuthenticator authenticator = addPasskey(registered(username));
        authenticator.verifiesUser = false;

        assertStatus(401, signIn(new Browser(), username, authenticator));
    }

    @Test
    void anAnswerIsAcceptedOnlyOnce() throws Exception {
        String username = newUsername();
        SoftwareAuthenticator authenticator = addPasskey(registered(username));
        Browser browser = new Browser();
        JsonNode options = startSignIn(browser, username);
        Map<String, String> answer = Map.of("ceremonyId", options.get("ceremonyId").asText(),
                "responseJson", authenticator.get(options));

        assertStatus(200, browser.postJson(SIGN_IN + "finish", answer));
        assertStatus(401, new Browser().postJson(SIGN_IN + "finish", answer));
    }

    @Test
    void aCopiedAuthenticatorIsNoticedByItsCounter() throws Exception {
        String username = newUsername();
        SoftwareAuthenticator authenticator = addPasskey(registered(username));
        authenticator.signCount = 5;
        assertStatus(200, signIn(new Browser(), username, authenticator));

        authenticator.signCount = 4;

        assertStatus(401, signIn(new Browser(), username, authenticator));
    }

    @Test
    void someoneElsesPasskeyDoesNotOpenTheAccount() throws Exception {
        String victim = newUsername();
        addPasskey(registered(victim));
        SoftwareAuthenticator attackers = addPasskey(registered(newUsername()));

        assertStatus(401, signIn(new Browser(), victim, attackers));
    }

    @Test
    void namesWithoutPasskeysLookLikeNamesWithThem() throws Exception {
        String withPasskey = newUsername();
        addPasskey(registered(withPasskey));
        String without = newUsername();
        registered(without);
        String unknown = newUsername();

        for (String name : new String[]{withPasskey, without, unknown}) {
            JsonNode publicKey = startSignIn(new Browser(), name).get("publicKey");
            assertEquals(1, publicKey.get("allowCredentials").size(), name);
            assertEquals("required", publicKey.get("userVerification").asText());
        }
        assertEquals(startSignIn(new Browser(), unknown).at("/publicKey/allowCredentials"),
                startSignIn(new Browser(), unknown).at("/publicKey/allowCredentials"));
    }

    @Test
    void removingAPasskeyNeedsThePassword() throws Exception {
        String username = newUsername();
        Browser owner = registered(username);
        SoftwareAuthenticator authenticator = addPasskey(owner);
        long id = read(owner.send(get("/api/auth/webauthn/credentials"))).get(0).get("id").asLong();
        Browser someoneElse = registered(newUsername());
        String remove = "/api/auth/webauthn/credentials/" + id + "/remove";

        assertStatus(403, owner.postJson(remove, Map.of("password", "wrong-password")));
        assertStatus(404, someoneElse.postJson(remove, Map.of("password", PASSWORD)));
        assertStatus(200, signIn(new Browser(), username, authenticator));

        String approval = approveWithPasskey(owner, authenticator, Map.of("type", "CHANGE_SECURITY"));
        assertStatus(200, owner.send(post(remove).header("X-Approval", approval)
                .content(json.writeValueAsString(Map.of("password", PASSWORD)))));

        assertStatus(401, signIn(new Browser(), username, authenticator));
    }
}
