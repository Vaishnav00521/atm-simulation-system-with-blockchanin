package app.cashflow.bank;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the Demo Bank in this service's tests: records what it is sent, checks the signature
 * the way the real bank will, and answers as told. JDK only, nothing to install.
 */
final class FakeBank {

    record Seen(String method, String path, String body, boolean signatureOk) {}

    enum Mode { ANSWER, DROP }

    private final HttpServer server;
    private final String secret;
    final List<Seen> seen = new CopyOnWriteArrayList<>();
    volatile Mode mode = Mode.ANSWER;
    volatile int redeemStatus = 200;
    volatile String redeemBody = "{}";

    FakeBank(String secretTheCashflowPlatformSignsWith) throws IOException {
        this.secret = secretTheCashflowPlatformSignsWith;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void stop() {
        server.stop(0);
    }

    void reset() {
        seen.clear();
        mode = Mode.ANSWER;
        redeemStatus = 200;
    }

    List<Seen> to(String pathEnding) {
        return seen.stream().filter(request -> request.path().endsWith(pathEnding)).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readAllBytes();
        String signature = exchange.getRequestHeaders().getFirst("X-Signature");
        long timestamp = Long.parseLong(exchange.getRequestHeaders().getFirst("X-Timestamp"));
        boolean ok = ServiceSignature.matches(secret, signature, exchange.getRequestMethod(),
                exchange.getRequestURI().getRawPath(), exchange.getRequestURI().getRawQuery(), timestamp, body)
                && "cashflow".equals(exchange.getRequestHeaders().getFirst("X-Service-Id"));
        seen.add(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(),
                new String(body, StandardCharsets.UTF_8), ok));
        if (mode == Mode.DROP) {
            exchange.close();
            return;
        }
        boolean redeem = exchange.getRequestURI().getPath().endsWith("/redeem");
        int code = redeem ? redeemStatus : 204;
        byte[] out = (redeem ? redeemBody : "").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, out.length == 0 || code == 204 ? -1 : out.length);
        if (out.length > 0 && code != 204) {
            exchange.getResponseBody().write(out);
        }
        exchange.close();
    }
}
