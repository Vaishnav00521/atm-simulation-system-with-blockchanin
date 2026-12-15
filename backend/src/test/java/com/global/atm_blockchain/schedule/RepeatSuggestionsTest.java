package com.global.atm_blockchain.schedule;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Repeating transfers offered as schedules, from the person's own history only. */
class RepeatSuggestionsTest extends ApiTestSupport {

    /** Makes a transfer and says it happened that many months ago, on the 5th. */
    private void transferMonthsAgo(User from, User to, String amount, int months) {
        long id = pay(from, PaymentType.TRANSFER, amount, to.getUsername(), newKey()).transaction().id();
        ZonedDateTime then = ZonedDateTime.now(ZoneId.systemDefault()).minusMonths(months).withDayOfMonth(5)
                .withHour(10);
        tamper("transactions", "update transactions set created_at = ? where id = ?", then.toOffsetDateTime(), id);
    }

    private JsonNode suggestions(User user) throws Exception {
        var response = send(user, get("/api/schedules/suggestions"));
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return body(response);
    }

    @Test
    void threeMonthsRunningIsOfferedAndLeftOutOnceAScheduleExists() throws Exception {
        User user = newUser("100000");
        User meera = newUser("0");
        transferMonthsAgo(user, meera, "1500", 3);
        transferMonthsAgo(user, meera, "1500", 2);
        transferMonthsAgo(user, meera, "1500", 1);

        JsonNode offered = suggestions(user);
        assertEquals(1, offered.size(), offered.toString());
        assertEquals(meera.getUsername(), offered.get(0).path("recipient").asText());
        assertAmount("1500", offered.get(0).path("amount"));
        assertEquals(5, offered.get(0).path("dayOfMonth").asInt());
        assertEquals("0 0 9 5 * *", offered.get(0).path("cronExpression").asText());

        // Making it is the person's step, approved as any schedule is
        var made = schedule(user, "{\"type\":\"TRANSFER\",\"amount\":1500,\"targetAddress\":\""
                + meera.getUsername() + "\",\"cronExpression\":\"0 0 9 5 * *\"}");
        assertEquals(200, made.getStatus(), made.getContentAsString());
        assertEquals(0, suggestions(user).size());
    }

    @Test
    void nothingIsOfferedAndNothingMovesWithoutAHabit() throws Exception {
        User user = newUser("1000");
        User meera = newUser("0");
        transferMonthsAgo(user, meera, "100", 2);
        transferMonthsAgo(user, meera, "100", 1);

        assertEquals(0, suggestions(user).size());
        assertEquals(0, jdbc.queryForObject("select count(*) from scheduled_transactions where user_id = ?",
                Integer.class, user.getId()));
    }

    @Test
    void anotherPersonsHabitIsNotMine() throws Exception {
        User payer = newUser("100000");
        User receiver = newUser("0");
        User other = newUser("100");
        transferMonthsAgo(payer, receiver, "1500", 3);
        transferMonthsAgo(payer, receiver, "1500", 2);
        transferMonthsAgo(payer, receiver, "1500", 1);

        assertEquals(0, suggestions(other).size());
        // Nor does the one who receives it get an offer to pay
        assertEquals(0, suggestions(receiver).size());
    }
}
