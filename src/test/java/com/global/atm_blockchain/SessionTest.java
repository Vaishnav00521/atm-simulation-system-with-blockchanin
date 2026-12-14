package com.global.atm_blockchain;

import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Short access tokens, rotating refresh cookies and logging out. */
class SessionTest extends AuthTestSupport {

    @Autowired private SessionService sessions;
    @Autowired private JwtUtil jwtUtil;

    @Test
    void theRefreshCookieIsOutOfReachOfScriptsAndOtherPaths() throws Exception {
        Browser browser = new Browser();
        MockHttpServletResponse response = register(browser, newUsername(), PASSWORD, PASSWORD);

        String cookie = response.getHeader("Set-Cookie");
        assertNotNull(cookie);
        for (String attribute : new String[]{"atm_refresh=", "HttpOnly", "Secure", "SameSite=Strict", "Path=/api/auth"}) {
            assertTrue(cookie.contains(attribute), attribute + " missing from " + cookie);
        }
        // Only hashes are stored
        assertEquals(0, jdbc.queryForObject("select count(*) from refresh_tokens where token_hash = ?", Integer.class,
                browser.refreshToken));
        assertTrue(browser.isSignedIn());
    }

    @Test
    void refreshingReplacesBothTokens() throws Exception {
        Browser browser = registered(newUsername());
        String firstRefresh = browser.refreshToken;
        browser.accessToken = null;

        assertStatus(200, browser.send(post("/api/auth/refresh")));

        assertNotEquals(firstRefresh, browser.refreshToken);
        assertTrue(browser.isSignedIn());
    }

    @Test
    void refreshAndLogoutNeedTheScriptHeader() throws Exception {
        Browser browser = registered(newUsername());
        for (String path : new String[]{"/api/auth/refresh", "/api/auth/logout"}) {
            MockHttpServletResponse forged = mvc.perform(post(path)
                            .cookie(new jakarta.servlet.http.Cookie("atm_refresh", browser.refreshToken)))
                    .andReturn().getResponse();
            assertStatus(403, forged);
        }
        assertStatus(200, browser.send(post("/api/auth/refresh")));
    }

    @Test
    void theCsrfTokenOfAnotherSessionIsRefused() throws Exception {
        Browser victim = registered(newUsername());
        Browser attacker = registered(newUsername());
        String own = victim.csrfToken;

        victim.csrfToken = attacker.csrfToken;
        assertStatus(403, victim.send(post("/api/auth/refresh")));
        assertStatus(403, victim.send(post("/api/auth/logout")));

        victim.csrfToken = own;
        assertStatus(200, victim.send(post("/api/auth/refresh")));
    }

    @Test
    void theCookiesAreStrictAndOnlyTheRefreshTokenIsHidden() throws Exception {
        Browser browser = new Browser();
        MockHttpServletResponse response = register(browser, newUsername(), PASSWORD, PASSWORD);
        var cookies = response.getHeaders("Set-Cookie");
        String refresh = cookies.stream().filter(c -> c.startsWith("atm_refresh=")).findFirst().orElseThrow();
        String csrf = cookies.stream().filter(c -> c.startsWith("atm_csrf=")).findFirst().orElseThrow();

        assertTrue(refresh.contains("HttpOnly") && refresh.contains("SameSite=Strict") && refresh.contains("Secure"));
        assertTrue(!csrf.contains("HttpOnly") && csrf.contains("SameSite=Strict") && csrf.contains("Secure"));
        // The access token lasts ten minutes
        var claims = new String(java.util.Base64.getUrlDecoder().decode(browser.accessToken.split("\\.")[1]));
        assertEquals(600, json.readTree(claims).get("exp").asLong() - json.readTree(claims).get("iat").asLong());
    }

    @Test
    void anotherTabRefreshingAtTheSameMomentStaysSignedIn() throws Exception {
        Browser browser = registered(newUsername());
        String shared = browser.refreshToken;
        assertStatus(200, browser.send(post("/api/auth/refresh")));

        Browser secondTab = new Browser();
        secondTab.address = browser.address;
        secondTab.refreshToken = shared;
        secondTab.csrfToken = browser.csrfToken;
        MockHttpServletResponse response = secondTab.send(post("/api/auth/refresh"));

        assertStatus(200, response);
        assertNull(response.getHeader("Set-Cookie"), "the first tab's new cookie must not be overwritten");
        assertTrue(secondTab.isSignedIn());
        assertTrue(browser.isSignedIn());
    }

    @Test
    void aReplacedRefreshTokenUsedLaterEndsTheSession() throws Exception {
        String username = newUsername();
        Browser owner = registered(username);
        String stolen = owner.refreshToken;
        assertStatus(200, owner.send(post("/api/auth/refresh")));
        jdbc.update("update refresh_tokens set rotated_at = ? where user_id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)), user(username).getId());

        Browser thief = new Browser();
        thief.refreshToken = stolen;
        thief.csrfToken = owner.csrfToken;
        assertStatus(401, thief.send(post("/api/auth/refresh")));

        assertFalse(owner.isSignedIn());
        assertStatus(401, owner.send(post("/api/auth/refresh")));
        assertEquals(1, jdbc.queryForObject("select count(*) from audit_log where username = ? "
                + "and action = 'REFRESH_REUSE'", Integer.class, username));
    }

    @Test
    void madeUpRefreshTokensAreRefused() throws Exception {
        for (String token : new String[]{"rubbish", UUID.randomUUID() + ".rubbish", ""}) {
            Browser browser = new Browser();
            browser.refreshToken = token;
            // No CSRF token can be made for a session that never was
            assertStatus(403, browser.send(post("/api/auth/refresh")));
        }
        assertStatus(401, new Browser().send(post("/api/auth/refresh")));
    }

    @Test
    void logoutTakesEffectAtOnce() throws Exception {
        Browser browser = registered(newUsername());
        String access = browser.accessToken;
        String refresh = browser.refreshToken;
        String csrf = browser.csrfToken;

        assertStatus(200, browser.send(post("/api/auth/logout")));
        assertNull(browser.refreshToken);

        browser.accessToken = access;
        browser.refreshToken = refresh;
        browser.csrfToken = csrf;
        assertFalse(browser.isSignedIn());
        assertStatus(401, browser.send(post("/api/auth/refresh")));
    }

    @Test
    void logoutWorksWithTheCookieAloneWhenTheAccessTokenHasGone() throws Exception {
        Browser browser = registered(newUsername());
        String refresh = browser.refreshToken;
        String csrf = browser.csrfToken;
        browser.accessToken = null;

        assertStatus(200, browser.send(post("/api/auth/logout")));

        browser.refreshToken = refresh;
        browser.csrfToken = csrf;
        assertStatus(401, browser.send(post("/api/auth/refresh")));
    }

    @Test
    void signingOutEverywhereEndsEverySessionOfThatUserOnly() throws Exception {
        String username = newUsername();
        Browser laptop = registered(username);
        Browser phone = new Browser();
        assertStatus(200, phone.login(username, PASSWORD));
        Browser someoneElse = registered(newUsername());

        MockHttpServletResponse response = laptop.send(post("/api/auth/logout-all"));

        assertStatus(200, response);
        assertEquals(2, read(response).get("sessions").asInt());
        assertFalse(laptop.isSignedIn());
        assertFalse(phone.isSignedIn());
        assertStatus(401, phone.send(post("/api/auth/refresh")));
        assertTrue(someoneElse.isSignedIn());
    }

    @Test
    void anAccessTokenFromAnotherAddressIsRefusedButTheOwnerCanRefresh() throws Exception {
        Browser browser = registered(newUsername());
        browser.address = nextAddress();

        assertFalse(browser.isSignedIn());
        assertStatus(200, browser.send(post("/api/auth/refresh")));
        assertTrue(browser.isSignedIn());
    }

    @Test
    void expiredAndSessionlessAccessTokensAreRefused() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        String session = jwtUtil.parse(browser.accessToken).sessionId();

        browser.accessToken = jwtUtil.generateToken(username, session, Duration.ofSeconds(-60));
        assertFalse(browser.isSignedIn());

        browser.accessToken = jwtUtil.generateToken(username, UUID.randomUUID().toString(), Duration.ofMinutes(5));
        assertFalse(browser.isSignedIn());

        // A real session, but claiming to be someone else
        String other = newUsername();
        registered(other);
        browser.accessToken = jwtUtil.generateToken(other, session, Duration.ofMinutes(5));
        assertFalse(browser.isSignedIn());
    }

    @Test
    void anExpiredSessionCannotBeRefreshedAndIsCleanedUp() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        Long userId = user(username).getId();
        jdbc.update("update refresh_tokens set expires_at = ? where user_id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusDays(2)), userId);

        assertFalse(browser.isSignedIn());
        assertStatus(401, browser.send(post("/api/auth/refresh")));

        sessions.deleteEnded();
        assertEquals(0, jdbc.queryForObject("select count(*) from refresh_tokens where user_id = ?", Integer.class, userId));
    }

    @Test
    void aSessionEndsTenMinutesAfterThePersonWasLastThere() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        Long userId = user(username).getId();
        String idle = "select extract(epoch from expires_at - last_used_at) from refresh_tokens where user_id = ?";
        String left = "select extract(epoch from expires_at - cast(? as timestamp)) from refresh_tokens where user_id = ?";
        assertEquals(600, jdbc.queryForObject(idle, Integer.class, userId));

        // One minute to go. New tokens are not a sign of a person, so refreshing changes nothing
        Timestamp soon = Timestamp.valueOf(LocalDateTime.now().plusMinutes(1));
        jdbc.update("update refresh_tokens set expires_at = ? where user_id = ?", soon, userId);
        assertStatus(200, browser.send(post("/api/auth/refresh")));
        assertEquals(0, jdbc.queryForObject(left, Integer.class, soon, userId));

        assertStatus(200, browser.send(post("/api/auth/keep-alive")));
        assertEquals(600, jdbc.queryForObject(idle, Integer.class, userId));
    }

    @Test
    void activityDoesNotCarryASessionPastItsLongestLife() throws Exception {
        String username = newUsername();
        Browser browser = registered(username);
        Long userId = user(username).getId();
        jdbc.update("update refresh_tokens set created_at = ? where user_id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusDays(30).plusMinutes(2)), userId);

        assertStatus(200, browser.send(post("/api/auth/keep-alive")));
        assertTrue(jdbc.queryForObject("select extract(epoch from expires_at - last_used_at) "
                + "from refresh_tokens where user_id = ?", Integer.class, userId) <= 120);
    }

    @Test
    void anEndedSessionCannotBeKeptAlive() throws Exception {
        Browser browser = registered(newUsername());
        String access = browser.accessToken;
        assertStatus(200, browser.send(post("/api/auth/logout")));

        browser.accessToken = access;
        assertStatus(401, browser.send(post("/api/auth/keep-alive")));
    }

    @Test
    void theScreenUnlocksOnlyWithTheRightPassword() throws Exception {
        Browser browser = registered(newUsername());

        assertStatus(403, browser.postJson("/api/auth/step-up", Map.of("password", "wrong-password")));
        assertStatus(403, browser.postJson("/api/auth/step-up", Map.of("totpCode", "123456")));
        assertStatus(200, browser.postJson("/api/auth/step-up", Map.of("password", PASSWORD)));
        assertStatus(401, new Browser().postJson("/api/auth/step-up", Map.of("password", PASSWORD)));
    }
}
