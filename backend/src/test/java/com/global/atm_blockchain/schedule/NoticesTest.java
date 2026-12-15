package com.global.atm_blockchain.schedule;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Notices before and after scheduled payments, and skipping one run. */
class NoticesTest extends ApiTestSupport {

    private static final String DAILY_WITHDRAWAL =
            "{\"type\":\"WITHDRAW\",\"amount\":30,\"cronExpression\":\"0 0 12 * * *\"}";

    @Autowired private ScheduledTransactionService schedules;

    private static void assertStatus(int expected, MockHttpServletResponse response) throws Exception {
        assertEquals(expected, response.getStatus(), response.getContentAsString());
    }

    private long scheduleOf(User user) throws Exception {
        MockHttpServletResponse made = schedule(user, DAILY_WITHDRAWAL);
        assertStatus(200, made);
        return body(made).path("id").asLong();
    }

    private int count(User user, String kind) {
        return jdbc.queryForObject("select count(*) from notices where user_id = ? and kind = ?",
                Integer.class, user.getId(), kind);
    }

    private JsonNode notices(User user) throws Exception {
        MockHttpServletResponse response = send(user, get("/api/notices"));
        assertStatus(200, response);
        return body(response);
    }

    /** Runs the job several times at the same instant, as two servers or a slow minute might. */
    private void runTogether(int times, LocalDateTime at) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(times);
        CyclicBarrier start = new CyclicBarrier(times);
        try {
            List<Future<?>> done = new ArrayList<>();
            for (int i = 0; i < times; i++) {
                done.add(threads.submit(() -> {
                    start.await();
                    schedules.executeDueSchedules(at);
                    return null;
                }));
            }
            for (Future<?> future : done) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void aRunComingUpIsAnnouncedOnceHoweverOftenTheJobLooks() throws Exception {
        User user = newUser("1000");
        scheduleOf(user);
        // Made a moment ago, with its first run within the day: no need to say so
        assertEquals(0, count(user, "UPCOMING_RUN"));

        LocalDateTime later = LocalDateTime.now().plusDays(2);
        schedules.executeDueSchedules(later);
        assertBalance("970", user);
        assertEquals(0, count(user, "UPCOMING_RUN"));

        // The next run is now within a day of "later"
        runTogether(4, later);
        schedules.executeDueSchedules(later);
        schedules.executeDueSchedules(later.plusMinutes(5));

        assertEquals(1, count(user, "UPCOMING_RUN"));
        JsonNode first = notices(user).path("notices").get(0);
        assertEquals("UPCOMING_RUN", first.path("kind").asText());
        assertTrue(first.path("detail").asText().contains("WITHDRAW of 30.00 INR runs at"), first.toString());
        assertEquals(1, notices(user).path("unseen").asInt());
        assertBalance("970", user);
    }

    @Test
    void aRunFarAwayIsNotAnnouncedYet() throws Exception {
        User user = newUser("1000");
        assertStatus(200, schedule(user,
                "{\"type\":\"WITHDRAW\",\"amount\":30,\"cronExpression\":\"0 0 12 1 1 *\"}"));

        schedules.executeDueSchedules(LocalDateTime.now());

        assertEquals(0, count(user, "UPCOMING_RUN"));
    }

    @Test
    void skippingSkipsOneRunAndTheNextHappens() throws Exception {
        User user = newUser("1000");
        long id = scheduleOf(user);

        MockHttpServletResponse skipped = send(user, post("/api/schedules/" + id + "/skip-next"));
        assertStatus(200, skipped);
        assertTrue(body(send(user, get("/api/schedules"))).get(0).path("skipNext").asBoolean());

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));
        assertBalance("1000", user);
        assertEquals(1, count(user, "RUN_SKIPPED"));
        assertEquals(Boolean.TRUE, jdbc.queryForObject("select active from scheduled_transactions where id = ?",
                Boolean.class, id));
        assertFalse(body(send(user, get("/api/schedules"))).get(0).path("skipNext").asBoolean());

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(4));
        assertBalance("970", user);
        assertEquals(1, count(user, "RUN_SKIPPED"));
    }

    @Test
    void aSkippedRunIsSkippedAndReportedOnceEvenWhenTheJobRunsTwiceAtOnce() throws Exception {
        User user = newUser("1000");
        long id = scheduleOf(user);
        assertStatus(200, send(user, post("/api/schedules/" + id + "/skip-next")));

        runTogether(4, LocalDateTime.now().plusDays(2));

        assertBalance("1000", user);
        assertEquals(1, count(user, "RUN_SKIPPED"));
    }

    @Test
    void anotherPersonsScheduleCannotBeSkippedAndIsNotFoundLikeAMissingOne() throws Exception {
        User owner = newUser("1000");
        User other = newUser("1000");
        long id = scheduleOf(owner);

        assertStatus(404, send(other, post("/api/schedules/" + id + "/skip-next")));
        assertStatus(404, send(other, post("/api/schedules/999999999/skip-next")));
        assertEquals(Boolean.FALSE, jdbc.queryForObject("select skip_next from scheduled_transactions where id = ?",
                Boolean.class, id));

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));
        assertBalance("970", owner);
    }

    @Test
    void aCancelledScheduleCannotBeSkipped() throws Exception {
        User user = newUser("1000");
        long id = scheduleOf(user);
        assertStatus(200, send(user, org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/schedules/" + id)));

        assertStatus(409, send(user, post("/api/schedules/" + id + "/skip-next")));
    }

    @Test
    void aRefusedRunLeavesANoticeWithItsReasonAndTheScheduleStaysOn() throws Exception {
        User user = newUser("10");
        long id = scheduleOf(user);

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));

        assertBalance("10", user);
        assertEquals(1, count(user, "RUN_FAILED"));
        String detail = notices(user).path("notices").get(0).path("detail").asText();
        assertTrue(detail.contains("was not made") && detail.contains("Insufficient INR balance"), detail);
        assertEquals(Boolean.TRUE, jdbc.queryForObject("select active from scheduled_transactions where id = ?",
                Boolean.class, id));
    }

    @Test
    void aRunRefusedBecauseOfAFreezeSaysSoAndTheNextOneWorks() throws Exception {
        User user = newUser("1000");
        scheduleOf(user);
        jdbc.update("insert into account_controls (user_id, frozen_at) values (?, now())", user.getId());

        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));

        assertBalance("1000", user);
        assertTrue(notices(user).path("notices").get(0).path("detail").asText().contains("frozen"));

        jdbc.update("update account_controls set frozen_at = null where user_id = ?", user.getId());
        schedules.executeDueSchedules(LocalDateTime.now().plusDays(4));
        assertBalance("970", user);
        assertEquals(1, count(user, "RUN_FAILED"));
    }

    @Test
    void aScheduleSwitchedOffTellsTheOwnerOnce() throws Exception {
        User user = newUser("1000");
        jdbc.update("insert into scheduled_transactions (user_id, type, currency, amount, cron_expression, active, "
                + "next_execution_time) values (?, 'WITHDRAW', 'INR', 1, '0 0 12 * * *', true, current_timestamp)",
                user.getId());

        runTogether(3, LocalDateTime.now().plusDays(2));

        assertBalance("1000", user);
        assertEquals(1, count(user, "SCHEDULE_OFF"));
        assertTrue(notices(user).path("notices").get(0).path("detail").asText().contains("never approved"));
    }

    @Test
    void noticesAreOnlyTheirOwnersAndCanBeMarkedRead() throws Exception {
        User user = newUser("10");
        User other = newUser("10");
        scheduleOf(user);
        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));
        JsonNode mine = notices(user);
        long id = mine.path("notices").get(0).path("id").asLong();
        assertEquals(1, mine.path("unseen").asInt());

        assertEquals(0, notices(other).path("notices").size());
        assertStatus(404, send(other, post("/api/notices/" + id + "/read")));
        assertEquals(1, notices(user).path("unseen").asInt());

        assertStatus(200, send(user, post("/api/notices/" + id + "/read")));
        assertStatus(200, send(user, post("/api/notices/" + id + "/read")));
        JsonNode after = notices(user);
        assertEquals(0, after.path("unseen").asInt());
        assertFalse(after.path("notices").get(0).path("readAt").isNull());
        assertStatus(404, send(user, post("/api/notices/999999999/read")));
    }

    @Test
    void theApplicationCannotRewriteANoticeOnlyMarkItRead() throws Exception {
        User user = newUser("10");
        scheduleOf(user);
        schedules.executeDueSchedules(LocalDateTime.now().plusDays(2));

        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("update notices set detail = 'changed' where user_id = ?", user.getId()));
        assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("delete from notices where user_id = ?", user.getId()));
        assertEquals(1, jdbc.update("update notices set read_at = now() where user_id = ?", user.getId()));
    }
}
