package app.cashflow.bank;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The contract in docs/openapi/integration-v1.yaml against the Cashflow Platform: the endpoints it names are the
 * ones this service has, an event as the file describes it is accepted, and every answer, success or refusal,
 * is one the file documents with the shape it gives. The bank's tests hold the other half of the contract.
 */
@SpringBootTest(properties = {
        "app.integration.enabled=true",
        "app.integration.bank-to-cashflow-secret=" + BankLinkTest.BANK_SECRET,
        "app.integration.cashflow-to-bank-secret=" + BankLinkTest.CASHFLOW_SECRET})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BankContractTest {

    private static final FakeBank BANK;
    private static OpenApiContract contract;

    static {
        try {
            BANK = new FakeBank(BankLinkTest.CASHFLOW_SECRET);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void bankAddress(DynamicPropertyRegistry registry) {
        registry.add("app.integration.bank-service-url", BANK::url);
    }

    @BeforeAll
    static void readTheFile() throws IOException {
        contract = OpenApiContract.load();
    }

    @AfterAll
    static void stopBank() {
        BANK.stop();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RequestMappingHandlerMapping mappings;

    @BeforeEach
    void freshBank() {
        BANK.reset();
    }

    @Test
    void theFileAndTheCashflowPlatformNameTheSameEndpoints() {
        Set<String> documented = new TreeSet<>(contract.operations(Set.of("cashflow", "service-cashflow", "health")));
        Set<String> served = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : mappings.getHandlerMethods().entrySet()) {
            Set<String> patterns = entry.getKey().getPathPatternsCondition() == null ? Set.of()
                    : entry.getKey().getPathPatternsCondition().getPatternValues();
            for (String pattern : patterns) {
                if (pattern.startsWith("/api/v1/")) {
                    entry.getKey().getMethodsCondition().getMethods()
                            .forEach(method -> served.add(method.name() + " " + OpenApiContract.normalise(pattern)));
                }
            }
        }
        assertThat(served).as("served by this service (actual) and documented (expected)").isEqualTo(documented);
    }

    @Test
    void everyAnswerIsOneTheFileDocuments() throws Exception {
        String owner = signIn();
        String stranger = signIn();
        long business = business(owner);
        String bankLink = "/api/v1/businesses/" + business + "/bank-link";
        String bankLinkSpec = "/api/v1/businesses/{business}/bank-link";
        UUID link = UUID.randomUUID();

        answer(null, "GET", "/api/v1/health", "/api/v1/health", null, 200);

        // Before and after the code is entered
        answer(owner, "GET", bankLinkSpec, bankLink, null, 200);
        BANK.redeemBody = "{\"linkId\":\"" + link + "\",\"state\":\"CONNECTED\",\"scopes\":[\"TRANSACTIONS\"]}";
        answer(stranger, "POST", bankLinkSpec, bankLink, "{\"code\":\"ABCD2345\"}", 404);
        answer(owner, "POST", bankLinkSpec, bankLink, "{\"code\":\"ABCD2345\"}", 201);
        answer(owner, "GET", bankLinkSpec, bankLink, null, 200);
        answer(stranger, "GET", bankLinkSpec, bankLink, null, 404);

        // Events: new, again, and every way of being refused
        String event = event(UUID.randomUUID(), link, 1);
        answerSigned("POST", "/api/v1/service/events", "/api/v1/service/events", null, event, 202);
        answerSigned("POST", "/api/v1/service/events", "/api/v1/service/events", null, event, 200);
        answerSigned("POST", "/api/v1/service/events", "/api/v1/service/events", null,
                event(UUID.randomUUID(), link, 2).replace("\"currency\"", "\"note\":\"x\",\"currency\""), 400);
        answerSigned("POST", "/api/v1/service/events", "/api/v1/service/events", null,
                event(UUID.randomUUID(), UUID.randomUUID(), 1), 404);
        answerSigned("POST", "/api/v1/service/events", "/api/v1/service/events", null,
                event(UUID.randomUUID(), link, 3).replace("\"currency\"", "\"balanceAfter\":\"5.00\",\"currency\""), 422);
        answerUnsigned("POST", "/api/v1/service/events", event, 401);

        // Reports for the daily comparison
        String today = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        answerSigned("GET", "/api/v1/service/links/{linkId}/summary", "/api/v1/service/links/" + link + "/summary",
                "date=" + today, null, 200);
        answerSigned("GET", "/api/v1/service/links/{linkId}/summary",
                "/api/v1/service/links/" + UUID.randomUUID() + "/summary", "date=" + today, null, 404);
        answerSigned("GET", "/api/v1/service/links/{linkId}/series", "/api/v1/service/links/" + link + "/series",
                "from=" + today + "&to=" + today + "&bucket=DAY", null, 200);
        answerUnsigned("GET", "/api/v1/service/links/{linkId}/summary", null, 401,
                "/api/v1/service/links/" + link + "/summary?date=" + today);

        // The bank ends it; the owner's own ending of a second link
        answerSigned("POST", "/api/v1/service/links/{linkId}/disconnect",
                "/api/v1/service/links/" + link + "/disconnect", null, "", 204);
        answerSigned("POST", "/api/v1/service/events", "/api/v1/service/events", null,
                event(UUID.randomUUID(), link, 4), 404);
        UUID second = UUID.randomUUID();
        BANK.redeemBody = "{\"linkId\":\"" + second + "\",\"state\":\"CONNECTED\",\"scopes\":[\"TRANSACTIONS\"]}";
        answer(owner, "POST", bankLinkSpec, bankLink, "{\"code\":\"QRST6789\"}", 201);
        answer(stranger, "DELETE", bankLinkSpec, bankLink, null, 404);
        answer(owner, "DELETE", bankLinkSpec, bankLink, null, 204);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private static String event(UUID id, UUID link, long sequence) {
        return "{\"eventId\":\"" + id + "\",\"linkId\":\"" + link + "\",\"type\":\"transaction.completed\","
                + "\"occurredAt\":\"" + Instant.now() + "\",\"sequence\":" + sequence
                + ",\"data\":{\"kind\":\"DEPOSIT\",\"amount\":\"25.00\",\"currency\":\"INR\"}}";
    }

    private String signIn() throws Exception {
        String phone = "9" + (100_000_000 + ThreadLocalRandom.current().nextInt(900_000_000));
        String ip = "10." + ThreadLocalRandom.current().nextInt(255) + "." + ThreadLocalRandom.current().nextInt(255) + ".1";
        MockHttpServletResponse sent = mvc.perform(post("/api/auth/code").with(r -> {
            r.setRemoteAddr(ip);
            return r;
        }).contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + phone + "\"}")).andReturn().getResponse();
        String code = json.readTree(sent.getContentAsString()).get("devCode").asText();
        MockHttpServletResponse verified = mvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}")).andReturn().getResponse();
        return json.readTree(verified.getContentAsString()).get("accessToken").asText();
    }

    private long business(String token) throws Exception {
        MockHttpServletResponse made = mvc.perform(post("/api/businesses").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token)
                .content("{\"legalName\":\"Sharma Fabricators\",\"udyamNumber\":\"UDYAM-MH-01-0000001\","
                        + "\"udyamCategory\":\"MICRO\",\"activity\":\"MANUFACTURING\"}")).andReturn().getResponse();
        return json.readTree(made.getContentAsString()).get("id").asLong();
    }

    private void answer(String token, String method, String specPath, String path, String content, int expected)
            throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (content != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(content);
        }
        checked(method, specPath, mvc.perform(builder).andReturn().getResponse(), expected);
    }

    private void answerSigned(String method, String specPath, String path, String query, String content, int expected)
            throws Exception {
        byte[] bytes = content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8);
        long now = Instant.now().getEpochSecond();
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method),
                path + (query == null ? "" : "?" + query))
                .header("X-Service-Id", "bank").header("X-Key-Id", "1").header("X-Timestamp", now)
                .header("X-Signature", ServiceSignature.sign(BankLinkTest.BANK_SECRET, method, path, query, now, bytes))
                .contentType("application/json");
        if (content != null) {
            builder.content(bytes);
        }
        checked(method, specPath, mvc.perform(builder).andReturn().getResponse(), expected);
    }

    private void answerUnsigned(String method, String specPath, String content, int expected) throws Exception {
        answerUnsigned(method, specPath, content, expected, specPath);
    }

    private void answerUnsigned(String method, String specPath, String content, int expected, String path)
            throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path)
                .contentType("application/json");
        if (content != null) {
            builder.content(content);
        }
        checked(method, specPath, mvc.perform(builder).andReturn().getResponse(), expected);
    }

    private void checked(String method, String specPath, MockHttpServletResponse response, int expected)
            throws Exception {
        String where = method + " " + specPath + " -> " + response.getStatus() + " " + response.getContentAsString();
        assertThat(response.getStatus()).as(where).isEqualTo(expected);
        assertThat(contract.answer(method, specPath, expected)).as("the file documents this status: " + where)
                .isNotNull();
        Map<String, Object> schema = contract.answerSchema(method, specPath, expected);
        String text = response.getContentAsString();
        if (schema == null) {
            assertThat(text).as("the file says there is no body: " + where).isEmpty();
            return;
        }
        JsonNode body = json.readTree(text);
        assertThat(contract.validate(schema, body)).as(where).isEmpty();
    }
}
