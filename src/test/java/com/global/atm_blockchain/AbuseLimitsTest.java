package com.global.atm_blockchain;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.config.properties.ChainProperties;
import com.global.atm_blockchain.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** One test per finding of the security audit that a request can show. */
@SpringBootTest(properties = {
        "app.features.demo-deposits=false",
        "app.rate-limit.all-requests-per-ip=40",
        "app.rate-limit.registrations-per-ip-per-day=2",
        "app.rate-limit.ai-per-account-per-day=2",
        "app.rate-limit.exports-per-account=2",
        "app.rate-limit.chain-payouts-per-day=2"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AbuseLimitsTest extends LedgerTestSupport {

    @Autowired MockMvc mvc;
    @Autowired SessionService sessions;

    private static int next;

    /** A new address for each caller, so that one test's limit does not reach another's. */
    private static synchronized String address() {
        return "198.51.100." + (++next);
    }

    private int status(MockHttpServletRequestBuilder request, String from) throws Exception {
        return mvc.perform(request.with(r -> {
            r.setRemoteAddr(from);
            return r;
        }).contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse().getStatus();
    }

    private int status(User user, MockHttpServletRequestBuilder request) throws Exception {
        String from = address();
        return status(request.header("Authorization", Bearer.of(sessions, user, from)), from);
    }

    @Test
    void moneyCannotBeCreatedUnlessDemoDepositsAreOn() throws Exception {
        User user = newUser("0", "0");
        int answer = status(user, post("/api/payments/deposit").header("Idempotency-Key", newKey())
                .content("{\"amount\":100,\"currency\":\"ETH\"}"));
        assertEquals(403, answer);
        assertBalance("0", user, CurrencyCode.ETH);
    }

    @Test
    void requestsWithoutASignInAreLimitedToo() throws Exception {
        String from = address();
        for (int i = 0; i < 40; i++) {
            assertEquals(401, status(get("/api/dashboard/metrics"), from));
        }
        assertEquals(429, status(get("/api/dashboard/metrics"), from));
        assertEquals(429, status(get("/ws"), from), "the live-updates handshake counts as well");
    }

    @Test
    void oneIpv6NetworkIsOneCaller() throws Exception {
        String body = "{\"username\":\"nobody\",\"password\":\"wrong-password\"}";
        for (int i = 1; i <= 5; i++) {
            assertEquals(401, status(post("/api/auth/login").content(body), "2001:db8:1:2::" + i));
        }
        assertEquals(429, status(post("/api/auth/login").content(body), "2001:db8:1:2:ffff::9"));
    }

    @Test
    void oneAddressCannotFarmAccounts() throws Exception {
        String from = address();
        String form = "{\"username\":\"%s\",\"password\":\"%s\",\"confirmPassword\":\"%<s\"}";
        for (int i = 1; i <= 2; i++) {
            assertEquals(200, status(post("/api/auth/register")
                    .content(form.formatted("farm" + i, "a long passphrase")), from));
        }
        assertEquals(429, status(post("/api/auth/register")
                .content(form.formatted("farm3", "a long passphrase")), from));
    }

    @Test
    void theAssistantHasADailyLimit() throws Exception {
        User user = newUser("0", "0");
        for (int i = 0; i < 2; i++) {
            assertEquals(200, status(user, post("/api/ai/chat").content("{\"message\":\"balance\"}")));
        }
        assertEquals(429, status(user, post("/api/ai/chat").content("{\"message\":\"balance\"}")));
    }

    @Test
    void exportsHaveTheirOwnSmallerLimit() throws Exception {
        User user = newUser("0", "0");
        for (int i = 0; i < 2; i++) {
            assertEquals(200, status(user, get("/api/export/transactions/csv")));
        }
        assertEquals(429, status(user, get("/api/export/statement/pdf")));
    }

    @Test
    void onChainPayoutsHaveADailyLimitForEveryoneTogether() throws Exception {
        for (int i = 0; i < 2; i++) {
            // The chain is off here, so the answer is "unavailable"; it is still counted
            assertEquals(503, status(newUser("0", "0"), post("/api/chain/withdrawals")
                    .header("Idempotency-Key", newKey()).content("{\"amount\":0.1}")));
        }
        assertEquals(429, status(newUser("0", "0"), post("/api/chain/withdrawals")
                .header("Idempotency-Key", newKey()).content("{\"amount\":0.1}")));
    }

    @Test
    void aPersonCannotQueueEndlessSchedules() throws Exception {
        User user = newUser("0", "0");
        String schedule = "{\"type\":\"WITHDRAW\",\"currency\":\"USD\",\"amount\":1,\"cronExpression\":\"0 0 0 * * *\"}";
        for (int i = 0; i < 20; i++) {
            assertEquals(200, status(user, post("/api/schedules").content(schedule)));
        }
        assertEquals(409, status(user, post("/api/schedules").content(schedule)));
    }

    @Test
    void onlyTestNetworksMayBeUsed() {
        assertThrows(IllegalStateException.class, () -> chain(137));
        assertThrows(IllegalStateException.class, () -> chain(56));
        chain(11155111);
        chain(31337);
    }

    private static ChainProperties chain(long chainId) {
        return new ChainProperties(true, "http://127.0.0.1:8545", chainId, "0x" + "a".repeat(40),
                "0x" + "1".repeat(64), "n", "", 1, new BigDecimal("0.5"), Duration.ofSeconds(1),
                Duration.ofMinutes(1), Duration.ofMinutes(1));
    }
}
