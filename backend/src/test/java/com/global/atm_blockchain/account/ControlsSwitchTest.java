package com.global.atm_blockchain.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.schedule.ScheduledTransactionService;
import com.global.atm_blockchain.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Every self-service feature has a switch. Off must only stop what is new: a freeze or a lower limit
 * that is already set stays in force, and a freeze can always be lifted, so no switch weakens an account.
 */
@SpringBootTest(properties = {
        "app.controls.freeze=false", "app.controls.own-limits=false", "app.controls.notices=false",
        "app.controls.insights=false", "app.controls.lisa-explains=false"})
class ControlsSwitchTest extends ApiTestSupport {

    private static final String DAILY_WITHDRAWAL =
            "{\"type\":\"WITHDRAW\",\"amount\":30,\"cronExpression\":\"0 0 12 * * *\"}";

    @Autowired private AccountControls controls;
    @Autowired private ScheduledTransactionService schedules;

    private static void assertStatus(int expected, MockHttpServletResponse response) throws Exception {
        assertEquals(expected, response.getStatus(), response.getContentAsString());
    }

    @Test
    void freezingIsGoneButAFreezeAlreadySetStillHoldsAndCanBeLifted() throws Exception {
        User user = newUser("1000");
        controls.freeze(user);

        assertStatus(404, send(newUser("10"), post("/api/account/freeze")));
        assertStatus(423, payment(user, "withdraw", newKey(), money("10")));
        assertBalance("1000", user);

        jdbc.update("update users set totp_enabled = true where id = ?", user.getId());
        String approval = approvals.grant(user, Approvals.Terms.SECURITY_CHANGE, Approvals.Method.TOTP, "test")
                .approvalId().toString();
        assertStatus(200, send(user, post("/api/account/unfreeze").header("X-Approval", approval)));
        assertStatus(200, payment(user, "withdraw", newKey(), money("10")));
        assertBalance("990", user);
    }

    @Test
    void ownLimitsCannotBeSetButOneAlreadySetStillHolds() throws Exception {
        User user = newUser("5000");
        controls.setLimits(user, new AccountControls.LimitRequest(new BigDecimal("1000"), null), null);

        assertStatus(404, send(user, put("/api/limits/own").content(json.writeValueAsString(Map.of("daily", 10)))));
        assertStatus(429, payment(user, "withdraw", newKey(), money("1500")));
        assertStatus(200, payment(user, "withdraw", newKey(), money("900")));
        assertBalance("4100", user);
    }

    @Test
    void theSummaryAndTheOffersToRepeatArePretendedNotToExist() throws Exception {
        User user = newUser("100");
        assertStatus(404, send(user, get("/api/insights/monthly")));
        assertStatus(404, send(user, get("/api/schedules/suggestions")));
    }

    @Test
    void noNoticeIsWrittenAndSkippingIsGoneButSchedulesStillRun() throws Exception {
        User user = newUser("1000");
        MockHttpServletResponse made = schedule(user, DAILY_WITHDRAWAL);
        assertStatus(200, made);
        long id = body(made).path("id").asLong();

        LocalDateTime later = LocalDateTime.now().plusDays(2);
        schedules.executeDueSchedules(later);
        schedules.executeDueSchedules(later);

        assertBalance("970", user);
        assertEquals(0, jdbc.queryForObject("select count(*) from notices where user_id = ?", Integer.class, user.getId()));
        assertStatus(404, send(user, post("/api/schedules/" + id + "/skip-next")));
        assertFalse(jdbc.queryForObject("select skip_next from scheduled_transactions where id = ?", Boolean.class, id));
    }

    @Test
    void theConfigTellsTheWebAppWhichFeaturesAreOff() throws Exception {
        JsonNode config = body(send(newUser("10"), get("/api/config"))).path("controls");
        for (String name : new String[]{"freeze", "ownLimits", "notices", "insights"}) {
            assertTrue(config.has(name) && !config.path(name).asBoolean(true), name + ": " + config);
        }
    }

    @Test
    void lisaDoesNotExplainLimitsWhenThatIsOffAndSaysNothingAboutThemUnasked() throws Exception {
        User user = newUser("100");
        MockHttpServletResponse response = send(user, post("/api/ai/chat").characterEncoding("UTF-8")
                .content(json.writeValueAsBytes(Map.of("message", "how much of my limit is left?", "language", "en"))));
        assertStatus(200, response);
        assertFalse(body(response).path("reply").asText().contains("You can still send or withdraw"), body(response).toString());
    }
}
