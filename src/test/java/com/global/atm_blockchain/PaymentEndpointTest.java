package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.User;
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
        User alice = newUser("100", "1");
        User bob = newUser("0", "0");

        MockHttpServletResponse deposit = payment(alice, "deposit", newKey(), money("50.25", "USD"));
        assertStatus(200, deposit);
        assertAmount("150.25", body(deposit).path("balanceAfter"));
        assertStatus(200, payment(alice, "withdraw", newKey(), money("0.25", "USD")));
        MockHttpServletResponse transfer = payment(alice, "transfer", newKey(), transferTo(bob, "0.4", "ETH"));
        assertStatus(200, transfer);

        assertBalance("150", alice, CurrencyCode.USD);
        assertBalance("0.6", alice, CurrencyCode.ETH);
        assertBalance("0.4", bob, CurrencyCode.ETH);
        assertLedgerMatchesBalances();

        JsonNode mine = history(alice, "").path("items");
        assertEquals(List.of("TRANSFER", "WITHDRAW", "DEPOSIT", "OPENING", "OPENING"),
                mine.findValuesAsText("type"));
        assertEquals("OUT", mine.get(0).path("direction").asText());
        assertEquals(bob.getUsername(), mine.get(0).path("counterparty").asText());

        JsonNode theirs = history(bob, "").path("items");
        assertEquals(1, theirs.size(), "bob sees only the incoming side");
        assertEquals("IN", theirs.get(0).path("direction").asText());
        assertEquals(alice.getUsername(), theirs.get(0).path("counterparty").asText());
        assertEquals(body(transfer).path("reference").asText() + "-IN", theirs.get(0).path("reference").asText());

        JsonNode metrics = body(send(alice, get("/api/dashboard/metrics")));
        assertAmount("150.00", metrics.path("fiatBalance"));
        assertAmount("0.60", metrics.path("cryptoBalance"));
    }

    @Test
    void historyIsPagedAndFiltered() throws Exception {
        User user = newUser("100", "1");
        for (int i = 1; i <= 5; i++) {
            assertStatus(200, payment(user, "withdraw", newKey(), money(String.valueOf(i), "USD")));
        }

        JsonNode second = history(user, "?size=2&page=1");
        assertEquals(7, second.path("totalElements").asInt());
        assertEquals(4, second.path("totalPages").asInt());
        assertAmount("3.00", second.path("items").get(0).path("amount"));
        assertEquals(1, history(user, "?currency=ETH").path("totalElements").asInt());
        assertEquals(5, history(user, "?type=WITHDRAW&currency=USD").path("totalElements").asInt());
        assertEquals(100, history(user, "?size=100000&page=-4").path("size").asInt());
        assertStatus(400, send(user, get("/api/transactions?currency=XYZ")));
    }

    @Test
    void badRequestsAreRefusedAndMoveNothing() throws Exception {
        User user = newUser("100", "1");
        User other = newUser("0", "0");

        assertStatus(400, payment(user, "withdraw", null, money("1", "USD")));
        assertStatus(400, payment(user, "withdraw", "has space", money("1", "USD")));
        assertStatus(400, payment(user, "withdraw", "schedule/1/x", money("1", "USD")));
        assertStatus(400, payment(user, "withdraw", "k".repeat(101), money("1", "USD")));
        assertStatus(400, payment(user, "deposit", newKey(), money("-5", "USD")));
        assertStatus(400, payment(user, "deposit", newKey(), money("0", "USD")));
        assertStatus(400, payment(user, "deposit", newKey(), money("1", "XYZ")));
        assertStatus(400, payment(user, "deposit", newKey(), "{\"currency\":\"USD\"}"));
        assertRefused(400, "amount: USD allows at most 2 decimal places",
                payment(user, "deposit", newKey(), money("1.001", "USD")));
        assertRefused(400, "amount: is too large",
                payment(user, "deposit", newKey(), money("1e16", "USD")));
        assertRefused(422, "Insufficient USD balance.",
                payment(user, "withdraw", newKey(), money("100.01", "USD")));
        assertRefused(400, "You cannot transfer to yourself.",
                payment(user, "transfer", newKey(), transferTo(user, "1", "USD")));
        assertRefused(404, "Recipient not found", payment(user, "transfer", newKey(),
                "{\"amount\":1,\"currency\":\"USD\",\"recipient\":\"nobody-here\"}"));
        assertStatus(400, payment(user, "transfer", newKey(), money("1", "USD")));
        assertStatus(422, payment(user, "transfer", newKey(), transferTo(other, "101", "USD")));

        assertBalance("100", user, CurrencyCode.USD);
        assertEquals(2, history(user, "").path("totalElements").asInt(), "only the opening entries");
        assertLedgerMatchesBalances();
    }

    @Test
    void smallEthAmountsAreExactAndWrittenPlainly() throws Exception {
        User user = newUser("0", "0");

        MockHttpServletResponse response = payment(user, "deposit", newKey(), money("0.000000000000000001", "ETH"));

        assertStatus(200, response);
        assertTrue(response.getContentAsString().contains("\"amount\":0.000000000000000001"),
                response.getContentAsString());
        assertBalance("0.000000000000000001", user, CurrencyCode.ETH);
    }

    @Test
    void aRetryReturnsTheFirstResultAndMovesMoneyOnce() throws Exception {
        User user = newUser("100", "0");
        User other = newUser("100", "0");
        String key = newKey();

        MockHttpServletResponse first = payment(user, "withdraw", key, money("40", "USD"));
        MockHttpServletResponse retry = payment(user, "withdraw", key, money("40.00", "USD"));

        assertStatus(200, retry);
        assertEquals("false", first.getHeader("Idempotent-Replayed"));
        assertEquals("true", retry.getHeader("Idempotent-Replayed"));
        assertEquals(body(first).path("id").asLong(), body(retry).path("id").asLong());
        assertAmount("60.00", body(retry).path("balanceAfter"));
        assertBalance("60", user, CurrencyCode.USD);

        String reused = "This Idempotency-Key was already used for a different request.";
        assertRefused(422, reused, payment(user, "withdraw", key, money("41", "USD")));
        assertRefused(422, reused, payment(user, "deposit", key, money("40", "USD")));
        assertRefused(422, reused, payment(user, "transfer", key, transferTo(other, "40", "USD")));

        // Keys belong to a user: the same text from someone else is a new request
        assertStatus(200, payment(other, "withdraw", key, money("40", "USD")));
        assertBalance("60", other, CurrencyCode.USD);
    }

    @Test
    void aRefusedRequestCanBeRetriedWithTheSameKey() throws Exception {
        User user = newUser("10", "0");
        String key = newKey();

        assertStatus(422, payment(user, "withdraw", key, money("20", "USD")));
        assertStatus(200, payment(user, "deposit", newKey(), money("20", "USD")));
        assertStatus(200, payment(user, "withdraw", key, money("20", "USD")));

        assertBalance("10", user, CurrencyCode.USD);
    }

    @Test
    void dailyLimitsAreSeparatePerCurrencyAndCountTransfers() throws Exception {
        User user = newUser("20000", "3");
        User friend = newUser("0", "0");

        assertStatus(200, payment(user, "deposit", newKey(), money("90000", "USD")));
        assertStatus(200, payment(user, "withdraw", newKey(), money("3000", "USD")));
        assertStatus(200, payment(user, "transfer", newKey(), transferTo(friend, "2000", "USD")));

        MockHttpServletResponse over = payment(user, "withdraw", newKey(), money("0.01", "USD"));
        assertStatus(429, over);
        assertEquals("VELOCITY_LIMIT_EXCEEDED", body(over).path("code").asText());
        assertEquals("USD", body(over).path("currency").asText());
        assertEquals(5000, body(over).path("dailyUsed").asInt());
        assertStatus(429, payment(user, "transfer", newKey(), transferTo(friend, "1", "USD")));
        assertStatus(200, payment(user, "deposit", newKey(), money("1", "USD")));

        // ETH has its own allowance of 1.5, untouched by the USD spending
        assertStatus(200, payment(user, "withdraw", newKey(), money("1", "ETH")));
        assertStatus(429, payment(user, "transfer", newKey(), transferTo(friend, "0.500000001", "ETH")));
        assertStatus(200, payment(user, "transfer", newKey(), transferTo(friend, "0.5", "ETH")));

        JsonNode usage = body(send(user, get("/api/prices/velocity")));
        assertEquals(5000, usage.path("fiatDailyUsed").asInt());
        assertAmount("1.50", usage.path("cryptoDailyUsed"));

        // Money received does not count against the receiver
        assertStatus(200, payment(friend, "withdraw", newKey(), money("2000", "USD")));
    }

    @Test
    void theWeeklyLimitCountsSevenDays() throws Exception {
        User user = newUser("50000", "0");
        List<Long> made = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            MockHttpServletResponse response = payment(user, "withdraw", newKey(), money("5000", "USD"));
            assertStatus(200, response);
            made.add(body(response).path("id").asLong());
            // Out of the 24-hour window, still inside the week
            jdbc.update("update transactions set timestamp = dateadd('DAY', -2, timestamp) where id = ?",
                    made.get(i));
        }

        MockHttpServletResponse over = payment(user, "withdraw", newKey(), money("1", "USD"));
        assertStatus(429, over);
        assertTrue(body(over).path("message").asText().startsWith("Weekly USD limit exceeded"));

        jdbc.update("update transactions set timestamp = dateadd('DAY', -8, timestamp) where id = ?", made.get(0));
        assertStatus(200, payment(user, "withdraw", newKey(), money("1", "USD")));
    }

    @Test
    void paymentsAndRefusalsAreAudited() throws Exception {
        User user = newUser("10", "0");

        payment(user, "withdraw", newKey(), money("4", "USD"));
        payment(user, "withdraw", newKey(), money("400", "USD"));

        List<String> events = jdbc.queryForList(
                "select concat(action, ' ', outcome) from audit_events where username = ? order by id",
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
