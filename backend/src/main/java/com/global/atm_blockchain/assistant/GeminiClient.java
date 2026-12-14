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
    public String ask(String instructions, String message) {
        if (!configured()) {
            throw new LlmUnavailableException("GEMINI_API_KEY is not set");
        }
        try {
            String body = json.writeValueAsString(Map.of(
                    "systemInstruction", Map.of("parts", List.of(Map.of("text", instructions))),
                    "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", message))))));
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

    private static String read(JsonNode response) {
        StringBuilder text = new StringBuilder();
        for (JsonNode part : response.path("candidates").path(0).path("content").path("parts")) {
            if (part.has("text") && !part.path("thought").asBoolean()) {
                text.append(part.path("text").asText());
            }
        }
        if (text.toString().isBlank()) {
            throw new LlmUnavailableException("The model returned nothing");
        }
        return text.toString().strip();
    }
}
