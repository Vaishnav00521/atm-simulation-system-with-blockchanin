package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.config.properties.IntegrationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * Calls the Cashflow Platform's /api/v1/service/** endpoints, signed. It follows no redirect, so a
 * signed request is never passed on to another address, and it carries no person's token.
 */
@Component
public class PeerClient {

    /** What came back. A status of 0 means there was no answer at all. */
    public record Reply(int status, String body, Duration retryAfter, String failure) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private static final Duration CONNECT = Duration.ofSeconds(5);
    private static final Duration TOTAL = Duration.ofSeconds(10);
    private static final int MAX_REPLY_CHARS = 64 * 1024;

    private final IntegrationProperties properties;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public PeerClient(IntegrationProperties properties) {
        this.properties = properties;
    }

    /** @param path the path on the Cashflow API, such as /api/v1/service/events; query is separate */
    public Reply call(String method, String path, String rawQuery, String jsonBody, String traceId) {
        long now = Instant.now().getEpochSecond();
        byte[] body = jsonBody == null ? new byte[0] : jsonBody.getBytes(StandardCharsets.UTF_8);
        String base = properties.cashflowServiceUrl().replaceAll("/+$", "");
        URI uri = URI.create(base + path + (rawQuery == null || rawQuery.isEmpty() ? "" : "?" + rawQuery));
        // What is signed is what is sent: the path as the receiver will see it, and the same bytes
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(TOTAL)
                .header("Accept", "application/json")
                .header("X-Service-Id", "bank")
                .header("X-Key-Id", "1")
                .header("X-Timestamp", Long.toString(now))
                .header("X-Signature", ServiceSignature.sign(properties.bankToCashflowSecret(), method,
                        uri.getRawPath(), rawQuery, now, body));
        if (traceId != null) {
            request.header("X-Trace-Id", traceId);
        }
        if (jsonBody != null) {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<String> reply = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            String text = reply.body() == null ? "" : reply.body();
            return new Reply(reply.statusCode(), text.length() > MAX_REPLY_CHARS ? "" : text,
                    retryAfter(reply), null);
        } catch (java.net.http.HttpTimeoutException timeout) {
            return new Reply(0, "", null, "The Cashflow Platform did not answer in time.");
        } catch (IOException failed) {
            return new Reply(0, "", null, "Could not connect to the Cashflow Platform.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Reply(0, "", null, "Interrupted before the Cashflow Platform answered.");
        }
    }

    private static Duration retryAfter(HttpResponse<String> reply) {
        return reply.headers().firstValue("Retry-After").map(value -> {
            try {
                return Duration.ofSeconds(Math.max(0, Long.parseLong(value.trim())));
            } catch (NumberFormatException notSeconds) {
                return null;
            }
        }).orElse(null);
    }
}
