package com.global.atm_blockchain.integration;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the Cashflow Platform in the bank's tests: records what it is sent, checks the
 * signature the way the real one will, and answers as told. JDK only, nothing to install.
 */
final class FakeCashflow {

    record Seen(String method, String path, String query, Map<String, String> headers, String body,
                boolean signatureOk) {}

    enum Mode { ACCEPT, DUPLICATE, DROP }

    private final HttpServer server;
    private final String secret;
    final List<Seen> seen = new CopyOnWriteArrayList<>();
    volatile int status = 202;
    volatile Mode mode = Mode.ACCEPT;
    volatile String retryAfter;
    volatile String summary =
            "{\"date\":\"2000-01-01\",\"count\":0,\"moneyIn\":\"0.00\",\"moneyOut\":\"0.00\",\"lastSequence\":0}";

    volatile String series = "{\"currency\":\"INR\",\"bucket\":\"DAY\",\"points\":[{\"start\":\"2026-12-01\","
            + "\"moneyIn\":\"100.00\",\"moneyOut\":\"30.00\",\"net\":\"70.00\"}],"
            + "\"totals\":{\"moneyIn\":\"100.00\",\"moneyOut\":\"30.00\",\"net\":\"70.00\"}}";

    FakeCashflow(String secretTheBankSignsWith) throws IOException {
        this.secret = secretTheBankSignsWith;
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
        status = 202;
        mode = Mode.ACCEPT;
        retryAfter = null;
    }

    List<Seen> to(String pathEnding) {
        return seen.stream().filter(request -> request.path().endsWith(pathEnding)).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readAllBytes();
        String query = exchange.getRequestURI().getRawQuery();
        String signature = exchange.getRequestHeaders().getFirst("X-Signature");
        long timestamp = Long.parseLong(exchange.getRequestHeaders().getFirst("X-Timestamp"));
        boolean ok = ServiceSignature.matches(secret, signature, exchange.getRequestMethod(),
                exchange.getRequestURI().getRawPath(), query, timestamp, body)
                && "bank".equals(exchange.getRequestHeaders().getFirst("X-Service-Id"));
        seen.add(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(), query,
                Map.of("X-Trace-Id", String.valueOf(exchange.getRequestHeaders().getFirst("X-Trace-Id")),
                        "X-Service-Id", String.valueOf(exchange.getRequestHeaders().getFirst("X-Service-Id"))),
                new String(body, StandardCharsets.UTF_8), ok));
        if (mode == Mode.DROP) {
            exchange.close();
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String answer;
        int code;
        if (path.endsWith("/summary")) {
            code = 200;
            answer = summary;
        } else if (path.endsWith("/series")) {
            code = 200;
            answer = series;
        } else if (path.endsWith("/disconnect")) {
            code = 204;
            answer = "";
        } else {
            code = mode == Mode.DUPLICATE ? 200 : status;
            answer = mode == Mode.DUPLICATE ? "{\"duplicate\":true}" : "{\"duplicate\":false}";
        }
        if (retryAfter != null) {
            exchange.getResponseHeaders().add("Retry-After", retryAfter);
        }
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        byte[] out = answer.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(code, code == 204 ? -1 : out.length);
        if (code != 204) {
            exchange.getResponseBody().write(out);
        }
        exchange.close();
    }
}
