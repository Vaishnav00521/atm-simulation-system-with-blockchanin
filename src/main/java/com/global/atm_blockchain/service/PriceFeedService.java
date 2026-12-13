package com.global.atm_blockchain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ETH prices from CoinGecko, refreshed every minute. Until the first successful fetch there
 * is no price at all, and after a failure the last real one is kept: never an invented one.
 */
@Service
public class PriceFeedService {

    public record Prices(Map<String, Double> values, long lastFetchTime) {}

    /** Published after each successful fetch. */
    public record PricesUpdated(Map<String, Object> prices) {}

    private static final Logger log = LoggerFactory.getLogger(PriceFeedService.class);
    private static final String COINGECKO_URL =
            "https://api.coingecko.com/api/v3/simple/price?ids=ethereum&vs_currencies=usd,eur,inr";
    private static final List<String> CURRENCIES = List.of("usd", "eur", "inr");

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;

    private volatile Prices latest = new Prices(Map.of(), 0);

    public PriceFeedService(ObjectMapper objectMapper, ApplicationEventPublisher events) {
        this.objectMapper = objectMapper;
        this.events = events;
    }

    @Scheduled(fixedDelay = 60_000)
    public void refreshPrices() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(COINGECKO_URL))
                    .header("Accept", "application/json")
                    .header("User-Agent", "GlobalATM/1.0")
                    .timeout(Duration.ofSeconds(8))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                accept(objectMapper.readTree(response.body()).path("ethereum"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // Rate limits are routine; the previous price stays
            log.debug("Price refresh failed: {}", e.toString());
        }
    }

    /* Only a complete, positive set of prices replaces the current one. */
    void accept(JsonNode ethereum) {
        Map<String, Double> values = new LinkedHashMap<>();
        for (String currency : CURRENCIES) {
            double value = ethereum.path(currency).asDouble(0);
            if (value <= 0) {
                return;
            }
            values.put(currency, value);
        }
        latest = new Prices(Map.copyOf(values), System.currentTimeMillis());
        events.publishEvent(new PricesUpdated(asResponse()));
    }

    /** The prices by currency and when they were fetched (0: never). */
    public Map<String, Object> asResponse() {
        Prices current = latest;
        Map<String, Object> response = new LinkedHashMap<>(current.values());
        response.put("lastUpdated", current.lastFetchTime());
        return response;
    }
}
