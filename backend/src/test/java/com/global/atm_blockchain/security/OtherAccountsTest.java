package com.global.atm_blockchain.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Who is asking comes from the token. Naming someone else in the request changes nothing. */
class OtherAccountsTest extends ApiTestSupport {

    /* Every name a client might try for "whose account". */
    private String claiming(User victim, String rest) {
        return "{" + rest + ",\"userId\":" + victim.getId() + ",\"user_id\":" + victim.getId()
                + ",\"username\":\"" + victim.getUsername() + "\",\"from\":\"" + victim.getUsername()
                + "\",\"payerId\":" + victim.getId() + ",\"accountId\":" + account(victim) + "}";
    }

    private long account(User user) {
        return jdbc.queryForObject("select id from accounts where user_id = ?", Long.class, user.getId());
    }

    @Test
    void aRequestCannotSayWhoseMoneyMoves() throws Exception {
        User victim = newUser("1000");
        User attacker = newUser("1000");
        User third = newUser("0");

        assertEquals(200, payment(attacker, "withdraw", newKey(),
                claiming(victim, "\"amount\":10")).getStatus());
        assertEquals(200, payment(attacker, "transfer", newKey(),
                claiming(victim, "\"amount\":20,\"recipient\":\"" + third.getUsername() + "\"")).getStatus());
        assertEquals(200, payment(attacker, "deposit", newKey(),
                claiming(victim, "\"amount\":5")).getStatus());

        assertBalance("1000", victim);
        assertBalance("975", attacker);
        assertBalance("20", third);
        assertLedgerMatchesBalances();
    }

    @Test
    void aQueryCannotSayWhoseRecordsAreRead() throws Exception {
        User victim = newUser("90000");
        User attacker = newUser("100");
        MockHttpServletResponse paid = payment(victim, "withdraw", newKey(), money("43210.99"));
        assertEquals(200, paid.getStatus(), paid.getContentAsString());
        String reference = body(paid).path("reference").asText();
        payment(victim, "withdraw", newKey(), money("49999.99"));   // refused: the daily limit

        String claim = "?userId=" + victim.getId() + "&username=" + victim.getUsername()
                + "&accountId=" + account(victim);
        for (String path : List.of("/api/transactions", "/api/transactions/failed", "/api/audit/events",
                "/api/alerts", "/api/schedules", "/api/export/transactions/csv",
                "/api/dashboard/metrics", "/api/limits")) {
            MockHttpServletResponse response = send(attacker, get(path + claim));
            assertEquals(200, response.getStatus(), path);
            String text = response.getContentAsString();
            for (String secret : List.of(reference, "43210.99", "49999.99", victim.getUsername())) {
                assertFalse(text.contains(secret), path + " shows " + secret + ": " + text);
            }
        }

        JsonNode metrics = body(send(attacker, get("/api/dashboard/metrics" + claim)));
        assertAmount("100.00", metrics.path("balance"));
        assertAmount("0", body(send(attacker, get("/api/limits" + claim))).path("dailyUsed"));
    }
}
