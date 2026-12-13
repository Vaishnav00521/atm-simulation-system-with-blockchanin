package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Checks the access rule of every endpoint the application exposes. A new endpoint is
 * expected to need a login; to make one public it has to be added to {@link #PUBLIC}.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AccessRulesTest {

    private static final Set<String> PUBLIC = Set.of(
            "GET /",
            "GET /api/prices/eth",
            "GET /api/config",
            "POST /api/auth/register",
            "POST /api/auth/login",
            "POST /api/auth/precheck",
            "POST /api/auth/refresh",
            "POST /api/auth/logout",
            "POST /api/auth/webauthn/authenticate/start",
            "POST /api/auth/webauthn/authenticate/finish");

    private static final String LOGIN_REQUIRED = "Please log in.";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private final AtomicInteger nextIp = new AtomicInteger(1);

    @Test
    void everyEndpointIsPublicOnlyIfListed() throws Exception {
        Set<String> endpoints = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mappings.getHandlerMethods().entrySet()) {
            if (!entry.getValue().getBeanType().getName().startsWith("com.global")) {
                continue; // Spring's own /error handler
            }
            RequestMappingInfo info = entry.getKey();
            info.getMethodsCondition().getMethods().forEach(method ->
                    info.getPathPatternsCondition().getPatternValues()
                            .forEach(path -> endpoints.add(method + " " + path)));
        }
        assertTrue(endpoints.containsAll(PUBLIC), "PUBLIC lists an endpoint that does not exist: " + endpoints);

        List<org.junit.jupiter.api.function.Executable> checks = new ArrayList<>();
        for (String endpoint : endpoints) {
            String[] parts = endpoint.split(" ");
            MockHttpServletResponse response = send(HttpMethod.valueOf(parts[0]), parts[1].replaceAll("\\{[^}]+}", "1"));
            boolean refused = LOGIN_REQUIRED.equals(message(response));
            checks.add(() -> assertEquals(!PUBLIC.contains(endpoint), refused,
                    endpoint + " answered " + response.getStatus()));
        }
        assertAll(checks);
    }

    @Test
    void forgedTokenAndUnknownPathAreRefused() throws Exception {
        MockHttpServletResponse forged = mvc.perform(get("/api/dashboard/metrics")
                .header("Authorization", "Bearer not.a.token")).andReturn().getResponse();
        assertEquals(401, forged.getStatus());

        assertEquals(401, send(HttpMethod.GET, "/h2-console/").getStatus());
        assertEquals(401, send(HttpMethod.GET, "/anything-else").getStatus());
    }

    private MockHttpServletResponse send(HttpMethod method, String path) throws Exception {
        String ip = "198.51.100." + nextIp.getAndIncrement(); // keeps clear of the rate limit
        return mvc.perform(request(method, path)
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andReturn().getResponse();
    }

    private String message(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString();
        return body.startsWith("{") ? json.readTree(body).path("message").asText() : "";
    }
}
