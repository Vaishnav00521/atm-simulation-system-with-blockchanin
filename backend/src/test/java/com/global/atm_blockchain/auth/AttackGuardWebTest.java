package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.support.Bearer;
import com.global.atm_blockchain.support.LedgerTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** What an attacking address meets, request by request. */
@SpringBootTest(properties = "app.attack-guard.strikes=3")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AttackGuardWebTest extends LedgerTestSupport {

    private static final String WRONG = "{\"username\":\"nobody\",\"password\":\"wrong-password\"}";

    @Autowired MockMvc mvc;
    @Autowired SessionService sessions;
    @Autowired AttackGuard guard;

    private int status(MockHttpServletRequestBuilder request, String from) throws Exception {
        return mvc.perform(request.with(r -> {
            r.setRemoteAddr(from);
            return r;
        }).contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse().getStatus();
    }

    private int logIn(String from) throws Exception {
        return status(post("/api/auth/login").content(WRONG), from);
    }

    @Test
    void guessingPasswordsShutsTheAddressOutOfSigningInOnly() throws Exception {
        String attacker = "198.51.100.21";
        User neighbour = newUser("0");
        String token = Bearer.of(sessions, neighbour, attacker);

        for (int i = 0; i < 3; i++) {
            assertEquals(401, logIn(attacker));
        }
        assertEquals(429, logIn(attacker));
        assertEquals(429, status(post("/api/auth/register").content("{}"), attacker));
        assertEquals(429, status(post("/api/auth/webauthn/authenticate/start").content("{}"), attacker));

        // Someone already signed in behind the same address carries on, and others can sign in
        assertEquals(200, status(get("/api/dashboard/metrics").header("Authorization", token), attacker));
        assertEquals(401, logIn("198.51.100.22"));

        assertEquals(1, jdbc.queryForObject(
                "select count(*) from audit_log where action = 'ADDRESS_BLOCKED' and ip_address = ?",
                Integer.class, attacker));
        assertTrue(guard.blocked().stream().anyMatch(block -> block.address().equals(attacker)));
    }

    @Test
    void lookingForSecretFilesShutsTheScannerOut() throws Exception {
        String scanner = "198.51.100.31";
        assertEquals(404, status(get("/api/.env"), scanner));
        assertEquals(429, logIn(scanner));
    }

    @Test
    void ordinaryRequestsAreNotHeldAgainstAnyone() throws Exception {
        String visitor = "198.51.100.41";
        for (int i = 0; i < 6; i++) {
            // An expired or missing token is routine: it is how the web app learns to refresh
            assertEquals(401, status(get("/api/dashboard/metrics"), visitor));
        }
        assertEquals(401, logIn(visitor));
    }
}
