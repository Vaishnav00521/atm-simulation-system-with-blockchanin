package com.global.atm_blockchain.common;

import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.auth.AttackGuard;
import com.global.atm_blockchain.auth.JwtUtil;
import com.global.atm_blockchain.auth.RateLimits;
import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.config.SecurityConfig;
import com.global.atm_blockchain.config.properties.PropertiesConfig;
import com.global.atm_blockchain.schedule.RepeatSuggestions;
import com.global.atm_blockchain.schedule.ScheduledTransactionController;
import com.global.atm_blockchain.schedule.ScheduledTransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Web layer only: services are mocked, so no database is started. */
@WebMvcTest(controllers = ScheduledTransactionController.class)
@ActiveProfiles("test")
@Import({SecurityConfig.class, PropertiesConfig.class, JwtUtil.class, ClientIpResolver.class,
        RateLimits.class})
class ErrorFormatWebTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private ScheduledTransactionService scheduledTransactionService;
    @MockitoBean private RepeatSuggestions repeatSuggestions;
    @MockitoBean private SessionService sessionService;
    @MockitoBean private AuditLogService auditLogService;
    @MockitoBean private AttackGuard attackGuard;

    @Test
    void unexpectedErrorsDoNotExposeInternals() throws Exception {
        when(scheduledTransactionService.getUserSchedules(any()))
                .thenThrow(new IllegalStateException("jdbc:mysql://secret-host password=hunter2"));

        mvc.perform(get("/api/schedules").with(user("alice")))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred."))
                .andExpect(jsonPath("$.requestId").exists())
                .andExpect(content().string(not(containsString("hunter2"))));
    }

    @Test
    void validationAndBadJsonUseTheSameFormat() throws Exception {
        mvc.perform(post("/api/schedules").with(user("alice")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"WITHDRAW\",\"amount\":-1,\"cronExpression\":\"@daily\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("amount: must be greater than 0"));

        mvc.perform(post("/api/schedules").with(user("alice")).contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());

        mvc.perform(put("/api/schedules").with(user("alice")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.message").exists());

        mvc.perform(get("/nope").with(user("alice")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Not found"));
    }

    @Test
    void loginRequiredUsesTheSameFormat() throws Exception {
        mvc.perform(get("/api/schedules"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.message").value("Please log in."));
    }

    @Test
    void requestIdIsReusedOnlyWhenSafe() throws Exception {
        mvc.perform(get("/api/schedules").header("X-Request-Id", "abc-123"))
                .andExpect(header().string("X-Request-Id", "abc-123"))
                .andExpect(jsonPath("$.requestId").value("abc-123"));
        mvc.perform(get("/api/schedules").header("X-Request-Id", "x forged log line"))
                .andExpect(header().string("X-Request-Id", not(containsString("forged"))));
    }
}
