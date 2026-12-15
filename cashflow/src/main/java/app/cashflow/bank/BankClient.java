package app.cashflow.bank;

import app.cashflow.config.AppProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Calls the Demo Bank's /api/v1/service/** endpoints, signed. It follows no redirect, so a signed
 * request is never passed on to another address, and it carries no person's token.
 */
@Component
public class BankClient {

    /** What came back. A status of 0 means there was no answer at all. */
    public record Reply(int status, String body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private final AppProperties.Integration properties;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public BankClient(AppProperties properties) {
        this.properties = properties.integration();
    }

    public Reply call(String method, String path, String jsonBody) {
        long now = Instant.now().getEpochSecond();
        byte[] body = jsonBody == null ? new byte[0] : jsonBody.getBytes(StandardCharsets.UTF_8);
        URI uri = URI.create(properties.bankServiceUrl().replaceAll("/+$", "") + path);
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .header("X-Service-Id", "cashflow")
                .header("X-Key-Id", "1")
                .header("X-Timestamp", Long.toString(now))
                .header("X-Trace-Id", UUID.randomUUID().toString())
                .header("X-Signature", ServiceSignature.sign(properties.cashflowToBankSecret(), method,
                        uri.getRawPath(), null, now, body));
        if (jsonBody != null) {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<String> reply = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            String text = reply.body() == null ? "" : reply.body();
            return new Reply(reply.statusCode(), text.length() > 64 * 1024 ? "" : text);
        } catch (IOException failed) {
            return new Reply(0, "");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Reply(0, "");
        }
    }
}
