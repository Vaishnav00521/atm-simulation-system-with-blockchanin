package com.global.atm_blockchain.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.config.properties.AiProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Google's Gemini API (generateContent). The key travels in a header, never in the URL. */
@Component
public class GeminiClient implements LlmClient {

    static final String PROPOSE = "propose_payment";

    private static final Map<String, Object> PROPOSE_DECLARATION = Map.of(
            "name", PROPOSE,
            "description", "Show the user a payment for them to confirm or cancel. It does not move money. "
                    + "Call it only when the user clearly asks to deposit, withdraw or send money.",
            "parameters", Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "action", Map.of("type", "string", "enum", List.of("deposit", "withdraw", "transfer")),
                            "amount", Map.of("type", "string", "description", "Positive decimal number, e.g. 12.50"),
                            "currency", Map.of("type", "string", "enum", List.of("USD", "ETH")),
                            "target", Map.of("type", "string", "description",
                                    "Recipient's username, only for a transfer")),
                    "required", List.of("action", "amount", "currency")));

    private final AiProperties properties;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public GeminiClient(AiProperties properties, ObjectMapper json) {
        this.properties = properties;
        this.json = json;
    }

    @Override
    public boolean configured() {
        return !properties.apiKey().isBlank();
    }

    @Override
    public Answer ask(String instructions, String message) {
        if (!configured()) {
            throw new LlmUnavailableException("GEMINI_API_KEY is not set");
        }
        try {
            String body = json.writeValueAsString(Map.of(
                    "systemInstruction", Map.of("parts", List.of(Map.of("text", instructions))),
                    "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", message)))),
                    "tools", List.of(Map.of("functionDeclarations", List.of(PROPOSE_DECLARATION)))));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.baseUrl() + "/v1beta/models/" + properties.model()
                            + ":generateContent"))
                    .timeout(properties.timeout())
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", properties.apiKey().strip())
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new LlmUnavailableException("The model answered with status " + response.statusCode());
            }
            return read(json.readTree(response.body()));
        } catch (IOException e) {
            throw new LlmUnavailableException("The model could not be reached", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmUnavailableException("Interrupted while waiting for the model", e);
        }
    }

    private static Answer read(JsonNode response) {
        StringBuilder text = new StringBuilder();
        Suggestion suggestion = null;
        for (JsonNode part : response.path("candidates").path(0).path("content").path("parts")) {
            JsonNode call = part.path("functionCall");
            if (PROPOSE.equals(call.path("name").asText())) {
                JsonNode args = call.path("args");
                suggestion = new Suggestion(args.path("action").asText(null), args.path("amount").asText(null),
                        args.path("currency").asText(null), args.path("target").asText(null));
            } else if (part.has("text") && !part.path("thought").asBoolean()) {
                text.append(part.path("text").asText());
            }
        }
        if (suggestion == null && text.isEmpty()) {
            throw new LlmUnavailableException("The model returned nothing");
        }
        return new Answer(text.toString().strip(), suggestion);
    }
}
