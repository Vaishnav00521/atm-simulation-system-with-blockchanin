package com.global.atm_blockchain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PriceFeedServiceTest {

    private final ObjectMapper json = new ObjectMapper();
    private final List<Object> published = new ArrayList<>();
    private final PriceFeedService prices = new PriceFeedService(json, published::add);

    @Test
    void thereIsNoPriceUntilOneHasBeenFetched() throws Exception {
        assertEquals("{\"lastUpdated\":0}", json.writeValueAsString(prices.asResponse()));

        prices.accept(json.readTree("{\"usd\":2000.5}"));
        prices.accept(json.readTree("{\"usd\":0,\"eur\":1,\"inr\":1}"));

        assertEquals("{\"lastUpdated\":0}", json.writeValueAsString(prices.asResponse()),
                "an incomplete answer is ignored");
        assertEquals(0, published.size());

        prices.accept(json.readTree("{\"usd\":2000.5,\"eur\":1800,\"inr\":170000}"));

        assertEquals(2000.5, prices.asResponse().get("usd"));
        assertEquals(1, published.size());
    }
}
