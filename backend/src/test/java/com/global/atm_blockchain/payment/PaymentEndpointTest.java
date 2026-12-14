package com.global.atm_blockchain.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

class PaymentEndpointTest extends ApiTestSupport {

    private void assertStatus(int expected, MockHttpServletResponse response) throws Exception {
        assertEquals(expected, response.getStatus(), response.getContentAsString());
    }

    private void assertRefused(int status, String message, MockHttpServletResponse response) throws Exception {
        assertStatus(status, response);
        assertEquals(message, body(response).path("message").asText());
    }

    @Test
    void depositWithdrawAndTransferMoveMoneyAndAppearInHistory() throws Exception {
        User alice = newUser("100");
        User bob = newUser("0");

        MockHttpServletResponse deposit = payment(alice, "deposit", newKey(), money("50.25"));
        assertStatus(200, deposit);
        assertAmount("150.25", body(deposit).path("balanceAfter"));
        assertEquals("INR", body(deposit).path("currency").asText());
        assertStatus(200, payment(alice, "withdraw", newKey(), money("0.25")));
        MockHttpServletResponse transfer = payment(alice, "transfer", newKey(), transferTo(bob, "40"));
        assertStatus(200, transfer);

        assertBalance("110", alice);
        assertBalance("40", bob);
        assertLedgerMatchesBalances();

        JsonNode mine = history(alice, "").path("items");
        assertEquals(List.of("TRANSFER", "WITHDRAW", "DEPOSIT", "OPENING"), mine.findValuesAsText("type"));
        assertEquals("OUT", mine.get(0).path("direction").asText());
        assertEquals(bob.getUsername(), mine.get(0).path("counterparty").asText());

        // One movement, seen from the other side
        JsonNode theirs = history(bob, "").path("items");
        assertEquals(1, theirs.size(), "bob sees only what came to him");
        assertEquals("IN", theirs.get(0).path("direction").asText());
        assertEquals(alice.getUsername(), theirs.get(0).path("counterparty").asText());
        assertEquals(body(transfer).path("reference").asText(), theirs.get(0).path("reference").asText());

        JsonNode metrics = body(send(alice, get("/api/dashboard/metrics")));
        assertAmount("110.00", metrics.path("balance"));
        assertEquals("INR", metrics.path("currency").asText());
    }

    @Test
    void historyIsPagedAndFiltered() throws Exception {
        User user = newUser("100");
        for (int i = 1; i <= 5; i++) {
            assertStatus(200, payment(user, "withdraw", newKey(), money(String.valueOf(i))));
        }

        JsonNode second = history(user, "?size=2&page=1");
        assertEquals(6, second.path("totalElements").asInt());
        assertEquals(3, second.path("totalPages").asInt());
        assertAmount("3.00", second.path("items").get(0).path("amount"));
        assertEquals(1, history(user, "?type=OPENING").path("totalElements").asInt());
        assertEquals(5, history(user, "?type=WITHDRAW").path("totalElements").asInt());
        assertEquals(100, history(user, "?size=100000&page=-4").path("size").asInt());
        assertStatus(400, send(user, get("/api/transactions?type=XYZ")));
    }

    @Test
    void badRequestsAreRefusedAndMoveNothing() throws Exception {
        User user = newUser("100");
        User other = newUser("0");

        assertStatus(400, payment(user, "withdraw", null, money("1")));
        assertStatus(400, payment(user, "withdraw", "has space", money("1")));
        assertStatus(400, payment(user, "withdraw", "schedule/1/x", money("1")));
        assertStatus(400, payment(user, "withdraw", "k".repeat(101), money("1")));
        assertStatus(400, payment(user, "deposit", newKey(), money("-5")));
        assertStatus(400, payment(user, "deposit", newKey(), money("0")));
        assertStatus(400, payment(user, "deposit", newKey(), "{}"));
        assertRefused(400, "currency: only INR is supported",
                payment(user, "deposit", newKey(), "{\"amount\":1,\"currency\":\"USD\"}"));
        assertRefused(400, "amount: INR allows at most 2 decimal places",
                payment(user, "deposit", newKey(), money("1.001")));
        assertRefused(400, "amount: is too large", payment(user, "deposit", newKey(), money("1e16")));
        assertRefused(422, "Insufficient INR balance.", payment(user, "withdraw", newKey(), money("100.01")));
        assertRefused(400, "You cannot transfer to yourself.",
                payment(user, "transfer", newKey(), transferTo(user, "1")));
        assertRefused(404, "Recipient not found", payment(user, "transfer", newKey(),
                "{\"amount\":1,\"recipient\":\"nobody-here\"}"));
        assertStatus(400, payment(user, "transfer", newKey(), money("1")));
        assertStatus(422, payment(user, "transfer", newKey(), transferTo(other, "101")));

        assertBalance("100", user);
        assertEquals(1, history(user, "").path("totalElements").asInt(), "only the opening entry");
        assertLedgerMatchesBalances();
    }

    @Test
    void amountsAreWrittenPlainlyWithTwoDecimals() throws Exception {
        User user = newUser("0");

        MockHttpServletResponse response = payment(user, "deposit", newKey(), money("1e5"));

        assertStatus(200, response);
        assertTrue(response.getContentAsString().contains("\"amount\":100000.00"), response.getContentAsString());
        assertBalance("100000", user);
    }

    @Test
    void aRetryReturnsTheFirstResultAndMovesMoneyOnce() throws Exception {
        User user = newUser("100");
        User other = newUser("100");
        String key = newKey();

        MockHttpServletResponse first = payment(user, "withdraw", key, money("40"));
        MockHttpServletResponse retry = payment(user, "withdraw", key, money("40.00"));

        assertStatus(200, retry);
        assertEquals("false", first.getHeader("Idempotent-Replayed"));
        assertEquals("true", retry.getHeader("Idempotent-Replayed"));
        assertEquals(body(first), body(retry), "the first result, unchanged");
        assertBalance("60", user);

        String reused = "This Idempotency-Key was already used for a different request.";
        assertRefused(409, reused, payment(user, "withdraw", key, money("41")));
        assertRefused(409, reused, payment(user, "deposit", key, money("40")));
        assertRefused(409, reused, payment(user, "transfer", key, transferTo(other, "40")));

        // Keys belong to a user: the same text from someone else is a new request
        assertStatus(200, payment(other, "withdraw", key, money("40")));
        assertBalance("60", other);
    }

    @Test
    void aRefusedRequestCanBeRetriedWithTheSameKey() throws Exception {
        User user = newUser("10");
        String key = newKey();

        assertStatus(422, payment(user, "withdraw", key, money("20")));
        assertStatus(200, payment(user, "deposit", newKey(), money("20")));
        assertStatus(200, payment(user, "withdraw", key, money("20")));

        assertBalance("10", user);
    }

    @Test
    void theRecipientsNameIsNotCaseSensitive() throws Exception {
        User user = newUser("10");
        User friend = newNamedUser("Meera-" + newKey().substring(0, 6), "0");

        assertStatus(200, payment(user, "transfer", newKey(), "{\"amount\":4,\"recipient\":\""
                + friend.getUsername().toUpperCase(java.util.Locale.ROOT) + "\"}"));

        assertBalance("4", friend);
        assertEquals(friend.getUsername(), history(user, "").path("items").get(0).path("counterparty").asText());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> newNamedUser(friend.getUsername().toLowerCase(java.util.Locale.ROOT), "0"),
                "a look-alike name cannot be registered");
    }

    @Test
    void theDailyLimitCountsWithdrawalsAndTransfers() throws Exception {
        User user = newUser("200000");
        User friend = newUser("0");

        assertStatus(200, payment(user, "deposit", newKey(), money("90000")));
        assertStatus(200, payment(user, "withdraw", newKey(), money("30000")));
        assertStatus(200, payment(user, "transfer", newKey(), transferTo(friend, "20000")));

        MockHttpServletResponse over = payment(user, "withdraw", newKey(), money("0.01"));
        assertStatus(429, over);
        assertEquals("VELOCITY_LIMIT_EXCEEDED", body(over).path("code").asText());
        assertEquals("INR", body(over).path("currency").asText());
        assertEquals(50000, body(over).path("dailyUsed").asInt());
        assertStatus(429, payment(user, "transfer", newKey(), transferTo(friend, "1")));
        assertStatus(200, payment(user, "deposit", newKey(), money("1")));

        JsonNode usage = body(send(user, get("/api/limits")));
        assertEquals(50000, usage.path("dailyUsed").asInt());
        assertEquals(50000, usage.path("dailyLimit").asInt());
        assertEquals(200000, usage.path("weeklyLimit").asInt());

        // Money received does not count against the receiver
        assertStatus(200, payment(friend, "withdraw", newKey(), money("20000")));
    }

    @Test
    void theWeeklyLimitCountsSevenDays() throws Exception {
        User user = newUser("500000");
        List<Long> made = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            MockHttpServletResponse response = payment(user, "withdraw", newKey(), money("50000"));
            assertStatus(200, response);
            made.add(body(response).path("id").asLong());
            // Out of the 24-hour window, still inside the week
            tamper("transactions", "update transactions set created_at = created_at - interval '2 days' "
                    + "where id = ?", made.get(i));
        }

        MockHttpServletResponse over = payment(user, "withdraw", newKey(), money("1"));
        assertStatus(429, over);
        assertTrue(body(over).path("message").asText().startsWith("Weekly INR limit exceeded"));

        tamper("transactions", "update transactions set created_at = created_at - interval '8 days' where id = ?",
                made.get(0));
        assertStatus(200, payment(user, "withdraw", newKey(), money("1")));
    }

    @Test
    void paymentsAndRefusalsAreAudited() throws Exception {
        User user = newUser("10");

        payment(user, "withdraw", newKey(), money("4"));
        payment(user, "withdraw", newKey(), money("400"));

        List<String> events = jdbc.queryForList(
                "select concat(action, ' ', outcome) from audit_log where username = ? "
                        + "and action <> 'APPROVAL_GRANTED' order by id",
                String.class, user.getUsername());
        assertEquals(List.of("WITHDRAW SUCCESS", "WITHDRAW_FAILED FAILURE"), events);
    }

    @Test
    void theBrowserMaySendTheIdempotencyKey() throws Exception {
        MockHttpServletResponse preflight = mvc.perform(options("/api/payments/withdraw")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "Idempotency-Key, Authorization"))
                .andReturn().getResponse();

        assertStatus(200, preflight);
        assertTrue(preflight.getHeader("Access-Control-Allow-Headers").contains("Idempotency-Key"));
    }
}
