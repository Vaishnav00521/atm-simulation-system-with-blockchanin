package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.JsonNode;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.User;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The assistant through the API, with a local server standing in for the model. */
@SpringBootTest(properties = {"app.ai.api-key=test-key-not-real", "app.ai.timeout=2s"})
class AssistantTest extends ApiTestSupport {

    private record Received(String path, String query, String key, String body) {}

    private static final List<Received> RECEIVED = new ArrayList<>();
    private static HttpServer model;
    private static volatile int status = 200;
    private static volatile String answer = "";
    private static volatile long delayMillis;

    @DynamicPropertySource
    static void model(DynamicPropertyRegistry registry) throws IOException {
        model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        model.setExecutor(Executors.newCachedThreadPool());
        model.createContext("/", exchange -> {
            RECEIVED.add(new Received(exchange.getRequestURI().getPath(), exchange.getRequestURI().getQuery(),
                    exchange.getRequestHeaders().getFirst("x-goog-api-key"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        model.start();
        registry.add("app.ai.base-url", () -> "http://127.0.0.1:" + model.getAddress().getPort());
    }

    @AfterAll
    static void stopModel() {
        model.stop(0);
    }

    @BeforeEach
    void reset() {
        RECEIVED.clear();
        status = 200;
        delayMillis = 0;
        answer = text("Hello from the model.");
    }

    @Test
    void aCommandBecomesAProposalAndMovesNothing() throws Exception {
        User user = newUser("100", "1");

        JsonNode reply = chat(user, "withdraw 40 usd", "en");

        assertEquals("withdraw", reply.at("/proposal/action").asText());
        assertAmount("40", reply.at("/proposal/amount"));
        assertEquals("USD", reply.at("/proposal/currency").asText());
        assertBalance("100", user, CurrencyCode.USD);
        assertTrue(RECEIVED.isEmpty(), "no need to ask the model");
    }

    @Test
    void confirmingAProposalIsAnOrdinaryPayment() throws Exception {
        User recipient = newUser("asha" + UUID.randomUUID().toString().substring(0, 6), "0", "0");
        User user = newUser("0", "1");

        JsonNode proposal = chat(user, "send 0.25 eth to " + recipient.getUsername(), "en").get("proposal");
        MockHttpServletResponse paid = payment(user, proposal.get("action").asText(), "confirm-1",
                json.writeValueAsString(Map.of("amount", proposal.get("amount").decimalValue(),
                        "currency", proposal.get("currency").asText(),
                        "recipient", proposal.get("target").asText())));

        assertEquals(200, paid.getStatus(), paid.getContentAsString());
        assertBalance("0.25", recipient, CurrencyCode.ETH);
        assertBalance("0.75", user, CurrencyCode.ETH);
    }

    @Test
    void aTransferWithoutARecipientAsksForOne() throws Exception {
        JsonNode reply = chat(newUser("10", "0"), "transfer 5 usd", "en");

        assertTrue(reply.get("proposal").isNull());
        assertTrue(reply.get("reply").asText().startsWith("Who should receive it"), reply.toString());
    }

    @Test
    void balancesAndHistoryAreAnsweredInTheChosenLanguage() throws Exception {
        User user = newUser("100", "2");

        String balance = chat(user, "मेरा बैलेंस दिखाओ", "hi").get("reply").asText();
        assertTrue(balance.startsWith("आपका बैलेंस"), balance);
        assertTrue(balance.contains("100.00 USD") && balance.contains("ETH"), balance);

        String history = chat(user, "show my transactions", "es").get("reply").asText();
        assertTrue(history.startsWith("Sus últimas transacciones"), history);
        assertTrue(history.contains("OPENING"), history);
        assertTrue(RECEIVED.isEmpty());
    }

    @Test
    void otherQuestionsGoToTheModelWithTheKeyInAHeader() throws Exception {
        User user = newUser("100", "2");

        JsonNode reply = chat(user, "What is a block?", "gu");

        assertEquals("Hello from the model.", reply.get("reply").asText());
        assertTrue(reply.get("proposal").isNull());
        Received request = RECEIVED.get(0);
        assertEquals("/v1beta/models/gemini-3.8-flash:generateContent", request.path());
        assertNull(request.query());
        assertEquals("test-key-not-real", request.key());
        assertTrue(request.body().contains("Gujarati") && request.body().contains("What is a block?"), request.body());
        assertFalse(request.body().contains(user.getUsername()), "the name is not the model's business");
    }

    @Test
    void theModelsSuggestionIsOnlyAProposalAndIsChecked() throws Exception {
        User user = newUser("100", "2");

        answer = call("withdraw", "25.00", "USD", null);
        JsonNode reply = chat(user, "I would like twenty five dollars in cash", "en");
        assertEquals("withdraw", reply.at("/proposal/action").asText());
        assertBalance("100", user, CurrencyCode.USD);

        for (String bad : new String[]{call("withdraw", "-5", "USD", null), call("withdraw", "1.005", "USD", null),
                call("withdraw", "5", "BTC", null), call("withdraw", "lots", "USD", null),
                call("drain", "5", "USD", null), call("transfer", "5", "USD", "x y")}) {
            answer = bad;
            assertTrue(chat(user, "do something", "en").get("proposal").isNull(), bad);
        }
    }

    @Test
    void aFailingOrSlowModelSaysSoPolitely() throws Exception {
        User user = newUser("100", "2");

        status = 500;
        assertTrue(chat(user, "What is a block?", "en").get("reply").asText().contains("unavailable"));

        status = 200;
        answer = "{}";
        assertTrue(chat(user, "What is a block?", "en").get("reply").asText().contains("unavailable"));

        answer = text("late");
        delayMillis = 4000;
        assertTrue(chat(user, "What is a block?", "en").get("reply").asText().contains("unavailable"));
    }

    @Test
    void emptyAndOversizedMessagesAreRefused() throws Exception {
        User user = newUser("1", "0");

        assertEquals(400, send(user, post("/api/ai/chat").content("{\"message\":\" \"}")).getStatus());
        assertEquals(400, send(user, post("/api/ai/chat")
                .content("{\"message\":\"" + "a".repeat(1001) + "\"}")).getStatus());
    }

    private JsonNode chat(User user, String message, String language) throws Exception {
        MockHttpServletResponse response = send(user, post("/api/ai/chat").characterEncoding("UTF-8")
                .content(json.writeValueAsBytes(Map.of("message", message, "language", language))));
        assertEquals(200, response.getStatus(), response.getContentAsString());
        return json.readTree(response.getContentAsByteArray());
    }

    private static String text(String text) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + text + "\"}]}}]}";
    }

    private static String call(String action, String amount, String currency, String target) {
        String extra = target == null ? "" : ",\"target\":\"" + target + "\"";
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"functionCall\":{\"name\":\"propose_payment\",\"args\":{"
                + "\"action\":\"" + action + "\",\"amount\":\"" + amount + "\",\"currency\":\"" + currency + "\""
                + extra + "}}}]}}]}";
    }
}
