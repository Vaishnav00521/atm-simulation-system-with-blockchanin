package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.ScheduledTransactionRepository;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.auth.SessionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ScheduleEndpointTest {

    private static final String VALID =
            "{\"type\":\"WITHDRAW\",\"currency\":\"USD\",\"amount\":10,\"cronExpression\":\"0 0 * * * ?\"}";

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private ScheduledTransactionRepository schedules;
    @Autowired private SessionService sessions;
    @Autowired private ObjectMapper json;

    private User newUser() {
        User user = new User();
        user.setUsername("u" + UUID.randomUUID().toString().substring(0, 12));
        user.setPassword("HASH-THAT-MUST-NOT-LEAK");
        return users.save(user);
    }

    private MockHttpServletResponse send(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request
                .header("Authorization", Bearer.of(sessions, user, "127.0.0.1"))
                .contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse();
    }

    private long create(User user, String body) throws Exception {
        MockHttpServletResponse response = send(user, post("/api/schedules").content(body));
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return json.readTree(response.getContentAsString()).get("id").asLong();
    }

    @Test
    void createdScheduleCanBeListedAndShowsNothingAboutTheUser() throws Exception {
        User user = newUser();
        long id = create(user, VALID);

        MockHttpServletResponse list = send(user, get("/api/schedules"));

        assertEquals(200, list.getStatus(), list.getContentAsString());
        assertEquals(id, json.readTree(list.getContentAsString()).get(0).get("id").asLong());
        assertFalse(list.getContentAsString().contains("HASH-THAT-MUST-NOT-LEAK"));
        assertFalse(list.getContentAsString().contains("user"));
    }

    @Test
    void negativeZeroAndUnknownValuesAreRefused() throws Exception {
        User user = newUser();
        for (String body : new String[]{
                "{\"type\":\"WITHDRAW\",\"currency\":\"USD\",\"amount\":-1000}",
                "{\"type\":\"WITHDRAW\",\"currency\":\"USD\",\"amount\":0}",
                "{\"type\":\"STEAL\",\"currency\":\"USD\",\"amount\":1}",
                "{\"type\":\"WITHDRAW\",\"currency\":\"XYZ\",\"amount\":1}",
                "{}"}) {
            assertEquals(400, send(user, post("/api/schedules").content(body)).getStatus(), body);
        }
        assertTrue(schedules.findByUser_Username(user.getUsername()).isEmpty());
    }

    @Test
    void anotherUsersScheduleCannotBeTakenOverOrCancelled() throws Exception {
        User owner = newUser();
        User other = newUser();
        long id = create(owner, VALID);

        long otherId = create(other, "{\"id\":" + id + ",\"type\":\"WITHDRAW\",\"currency\":\"USD\",\"amount\":1,\"cronExpression\":\"0 0 12 * * ?\"}");
        assertNotEquals(id, otherId);
        assertEquals(404, send(other, delete("/api/schedules/" + id)).getStatus());
        assertTrue(schedules.findById(id).orElseThrow().getActive());
        assertEquals(1, schedules.findByUser_Username(owner.getUsername()).size());

        assertEquals(200, send(owner, delete("/api/schedules/" + id)).getStatus());
        assertFalse(schedules.findById(id).orElseThrow().getActive());
    }
}
