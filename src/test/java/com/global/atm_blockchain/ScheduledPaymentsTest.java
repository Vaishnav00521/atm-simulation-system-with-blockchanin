package com.global.atm_blockchain;

import com.global.atm_blockchain.model.ScheduledTransaction;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.ScheduledTransactionRepository;
import com.global.atm_blockchain.service.ScheduledTransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

class ScheduledPaymentsTest extends ApiTestSupport {

    private static final String DAILY_AT_NOON = "0 0 12 * * *";

    @Autowired private ScheduledTransactionService job;
    @Autowired private ScheduledTransactionRepository schedules;

    private static String schedule(String type, String amount, String target, String cron) {
        return "{\"type\":\"" + type + "\",\"amount\":" + amount
                + (target == null ? "" : ",\"targetAddress\":\"" + target + "\"")
                + (cron == null ? "" : ",\"cronExpression\":\"" + cron + "\"") + "}";
    }

    private long create(User user, String type, String amount, String target) throws Exception {
        MockHttpServletResponse response = send(user, post("/api/schedules")
                .content(schedule(type, amount, target, DAILY_AT_NOON)));
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return body(response).path("id").asLong();
    }

    private ScheduledTransaction stored(long id) {
        return schedules.findById(id).orElseThrow();
    }

    /** Runs the job just after the schedule falls due, and returns that moment. */
    private LocalDateTime runWhenDue(long id) {
        LocalDateTime at = stored(id).getNextExecutionTime().plusSeconds(1);
        job.executeDueSchedules(at);
        return at;
    }

    private List<String> audit(User user) {
        return jdbc.queryForList("select action from audit_log where username = ? order by id",
                String.class, user.getUsername());
    }

    @Test
    void theFirstRunIsTheNextCronTime() throws Exception {
        User user = newUser("100");

        LocalDateTime next = stored(create(user, "DEPOSIT", "5", null)).getNextExecutionTime();

        assertEquals(12, next.getHour());
        assertEquals(0, next.getMinute());
        assertTrue(next.isAfter(LocalDateTime.now()));
        assertTrue(next.isBefore(LocalDateTime.now().plusDays(1).plusMinutes(1)));
    }

    @Test
    void eachTypeMovesMoneyTheRightWay() throws Exception {
        User user = newUser("100");
        User friend = newUser("0");
        long deposit = create(user, "DEPOSIT", "30", "ignored-for-deposits");
        create(user, "WITHDRAW", "10", null);
        long transfer = create(user, "TRANSFER", "25", friend.getUsername());
        assertNull(stored(deposit).getTargetAddress());

        runWhenDue(transfer); // all three are due at noon
        assertBalance("95", user);
        assertBalance("25", friend);
        assertLedgerMatchesBalances();
        assertEquals("OUT", history(user, "?type=TRANSFER").path("items").get(0).path("direction").asText());
    }

    @Test
    void itRunsOncePerDueTimeAndThenMovesOn() throws Exception {
        User user = newUser("100");
        long id = create(user, "WITHDRAW", "10", null);
        LocalDateTime due = stored(id).getNextExecutionTime();

        job.executeDueSchedules(due.minusSeconds(1));
        assertBalance("100", user);

        LocalDateTime ran = runWhenDue(id);
        job.executeDueSchedules(ran.plusSeconds(60));
        assertBalance("90", user);
        assertEquals(due.plusDays(1), stored(id).getNextExecutionTime().truncatedTo(ChronoUnit.SECONDS));

        // As if the app stopped after paying but before recording the next time
        schedules.reschedule(id, due);
        job.executeDueSchedules(ran);
        assertBalance("90", user);
        assertEquals(due.plusDays(1), stored(id).getNextExecutionTime().truncatedTo(ChronoUnit.SECONDS));

        // Down for a week: one run, not seven
        job.executeDueSchedules(due.plusDays(7).plusSeconds(1));
        assertBalance("80", user);
        assertEquals(due.plusDays(8), stored(id).getNextExecutionTime().truncatedTo(ChronoUnit.SECONDS));
        assertLedgerMatchesBalances();
    }

    @Test
    void aRefusedRunIsRecordedSkippedAndTriedAgainNextTime() throws Exception {
        User user = newUser("5");
        long id = create(user, "WITHDRAW", "10", null);
        LocalDateTime due = stored(id).getNextExecutionTime();

        runWhenDue(id);

        assertBalance("5", user);
        assertTrue(audit(user).contains("WITHDRAW_FAILED"));
        assertTrue(stored(id).getActive());
        assertTrue(stored(id).getNextExecutionTime().isAfter(due));

        pay(user, com.global.atm_blockchain.payment.PaymentType.DEPOSIT, "20", null, newKey());
        runWhenDue(id);
        assertBalance("15", user);
    }

    @Test
    void scheduledWithdrawalsCountAgainstTheDailyLimit() throws Exception {
        User user = newUser("200000");
        long first = create(user, "WITHDRAW", "40000", null);
        create(user, "WITHDRAW", "40000", null);

        runWhenDue(first);

        assertBalance("160000", user);
    }

    @Test
    void cancelledAndBrokenSchedulesDoNotPay() throws Exception {
        User user = newUser("100");
        long cancelled = create(user, "WITHDRAW", "10", null);
        long broken = create(user, "WITHDRAW", "10", null);
        assertEquals(200, send(user, delete("/api/schedules/" + cancelled)).getStatus());
        jdbc.update("update scheduled_transactions set cron_expression = 'never' where id = ?", broken);

        job.executeDueSchedules(LocalDateTime.now().plusDays(2));

        assertBalance("100", user);
        assertFalse(stored(broken).getActive());
        assertTrue(audit(user).contains("SCHEDULE_FAILED"));
    }

    @Test
    void schedulesThatCouldNotRunAreRefusedAtCreation() throws Exception {
        User user = newUser("100");
        String[][] cases = {
                {"400", schedule("WITHDRAW", "1", null, null)},
                {"400", schedule("WITHDRAW", "1", null, "every day")},
                {"400", schedule("WITHDRAW", "1", null, "0 0 0 31 2 *")},
                {"400", schedule("WITHDRAW", "1.005", null, DAILY_AT_NOON)},
                {"400", schedule("TRANSFER", "1", null, DAILY_AT_NOON)},
                {"400", schedule("TRANSFER", "1", user.getUsername(), DAILY_AT_NOON)},
                {"404", schedule("TRANSFER", "1", "nobody-here", DAILY_AT_NOON)},
                {"400", "{\"type\":\"WITHDRAW\",\"amount\":1,\"currency\":\"USD\",\"cronExpression\":\""
                        + DAILY_AT_NOON + "\"}"},
        };
        for (String[] test : cases) {
            MockHttpServletResponse response = send(user, post("/api/schedules").content(test[1]));
            assertEquals(Integer.parseInt(test[0]), response.getStatus(),
                    test[1] + " -> " + response.getContentAsString());
        }
        assertTrue(schedules.findByUser_Username(user.getUsername()).isEmpty());
    }
}
