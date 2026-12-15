package com.global.atm_blockchain.insights;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.YearMonth;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** The monthly summary: only the person's own money, and the same figures as the ledger. */
class InsightsTest extends ApiTestSupport {

    private JsonNode month(User user, String month) throws Exception {
        MockHttpServletResponse response = send(user, get("/api/insights/monthly" + (month == null ? "" : "?month=" + month)));
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return body(response);
    }

    private static Timestamp startOf(YearMonth month) {
        return Timestamp.from(month.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void totalsMatchWhatTheLedgerHolds() throws Exception {
        User user = newUser("1000");
        User asha = newUser("0");
        User bo = newUser("500");
        pay(user, PaymentType.DEPOSIT, "250.50", null, newKey());
        pay(user, PaymentType.WITHDRAW, "100", null, newKey());
        pay(user, PaymentType.TRANSFER, "60.25", asha.getUsername(), newKey());
        pay(bo, PaymentType.TRANSFER, "30", user.getUsername(), newKey());

        JsonNode summary = month(user, null);

        BigDecimal ledgerIn = jdbc.queryForObject("""
                select coalesce(sum(l.amount) filter (where l.amount > 0), 0)
                from ledger_entries l join accounts a on a.id = l.account_id
                join transactions t on t.id = l.transaction_id
                where a.user_id = ? and t.created_at >= ? and t.created_at < ?""", BigDecimal.class, user.getId(),
                startOf(YearMonth.now()), startOf(YearMonth.now().plusMonths(1)));
        BigDecimal ledgerOut = jdbc.queryForObject("""
                select coalesce(-sum(l.amount) filter (where l.amount < 0), 0)
                from ledger_entries l join accounts a on a.id = l.account_id
                join transactions t on t.id = l.transaction_id
                where a.user_id = ? and t.created_at >= ? and t.created_at < ?""", BigDecimal.class, user.getId(),
                startOf(YearMonth.now()), startOf(YearMonth.now().plusMonths(1)));
        assertAmount("1280.5", summary.path("moneyIn"));
        assertAmount("160.25", summary.path("moneyOut"));
        assertEquals(0, ledgerIn.compareTo(summary.path("moneyIn").decimalValue()));
        assertEquals(0, ledgerOut.compareTo(summary.path("moneyOut").decimalValue()));
        assertAmount("1120.25", summary.path("net"));
        assertEquals(YearMonth.now().toString(), summary.path("month").asText());
        assertEquals("INR", summary.path("currency").asText());

        // By type, from the person's side: a transfer in and a transfer out are different lines
        boolean sawTransferIn = false;
        boolean sawTransferOut = false;
        for (JsonNode line : summary.path("byType")) {
            sawTransferIn |= line.path("type").asText().equals("TRANSFER") && line.path("direction").asText().equals("IN");
            sawTransferOut |= line.path("type").asText().equals("TRANSFER") && line.path("direction").asText().equals("OUT");
        }
        assertTrue(sawTransferIn && sawTransferOut, summary.path("byType").toString());
    }

    @Test
    void theLargestCounterpartiesAreFiveAndOrderedByHowMuchMoved() throws Exception {
        User user = newUser("100000");
        String[] amounts = {"10", "70", "30", "60", "20", "50", "40"};
        User[] others = new User[amounts.length];
        for (int i = 0; i < amounts.length; i++) {
            others[i] = newUser("0");
            pay(user, PaymentType.TRANSFER, amounts[i], others[i].getUsername(), newKey());
        }

        JsonNode top = month(user, null).path("topCounterparties");

        assertEquals(5, top.size());
        assertEquals(others[1].getUsername(), top.get(0).path("username").asText());
        assertAmount("70", top.get(0).path("sent"));
        assertAmount("0", top.get(0).path("received"));
        assertEquals(others[3].getUsername(), top.get(1).path("username").asText());
        assertEquals(others[5].getUsername(), top.get(2).path("username").asText());
        assertEquals(others[6].getUsername(), top.get(3).path("username").asText());
        assertEquals(others[2].getUsername(), top.get(4).path("username").asText());
    }

    @Test
    void aMonthWithNothingInItIsZeroesNotAnError() throws Exception {
        User user = newUser("100");

        JsonNode empty = month(user, "2020-01");

        assertAmount("0", empty.path("moneyIn"));
        assertAmount("0", empty.path("moneyOut"));
        assertAmount("0", empty.path("net"));
        assertEquals(0, empty.path("byType").size());
        assertEquals(0, empty.path("topCounterparties").size());
        assertEquals("2019-12", empty.path("previous").path("month").asText());
        assertAmount("0", empty.path("previous").path("moneyOut"));
    }

    @Test
    void theChangeFromTheMonthBeforeIsReported() throws Exception {
        User user = newUser("0");
        User friend = newUser("0");
        pay(user, PaymentType.DEPOSIT, "1000", null, newKey());
        long lastMonth = pay(user, PaymentType.WITHDRAW, "300", null, newKey()).transaction().id();
        pay(user, PaymentType.WITHDRAW, "100", null, newKey());
        pay(friend, PaymentType.DEPOSIT, "5", null, newKey());
        tamper("transactions", "update transactions set created_at = ? where id = ?",
                startOf(YearMonth.now()).toInstant().minusSeconds(3600).atZone(ZoneId.systemDefault()).toOffsetDateTime(),
                lastMonth);

        JsonNode summary = month(user, null);

        assertAmount("100", summary.path("moneyOut"));
        assertAmount("300", summary.path("previous").path("moneyOut"));
        assertAmount("-200", summary.path("outChange"));
        assertEquals(YearMonth.now().minusMonths(1).toString(), summary.path("previous").path("month").asText());
    }

    @Test
    void anotherPersonsMoneyNeverAppears() throws Exception {
        User user = newUser("100");
        User asha = newUser("5000");
        User bo = newUser("0");
        pay(asha, PaymentType.TRANSFER, "777", bo.getUsername(), newKey());

        JsonNode mine = month(user, null);

        assertAmount("100", mine.path("moneyIn"));
        assertAmount("0", mine.path("moneyOut"));
        assertEquals(0, mine.path("topCounterparties").size());
        assertFalse(mine.toString().contains(asha.getUsername()));
        assertFalse(mine.toString().contains(bo.getUsername()));
    }

    @Test
    void aBadMonthIsRefusedAndSignedOutIsRefused() throws Exception {
        User user = newUser("100");

        for (String bad : new String[]{"2026-13", "december", "2026-1-1", "1999-12", "2999-01"}) {
            assertEquals(400, send(user, get("/api/insights/monthly?month=" + bad)).getStatus(), bad);
        }
        assertEquals(401, mvc.perform(get("/api/insights/monthly")).andReturn().getResponse().getStatus());
    }
}
