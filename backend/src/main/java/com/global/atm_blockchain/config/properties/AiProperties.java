package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * The language model behind the assistant. Without a key the assistant still answers
 * balance, history and simple payment requests itself.
 *
 * @param apiKey  GEMINI_API_KEY
 * @param model   a generateContent model id
 * @param timeout longest wait for an answer
 */
@ConfigurationProperties("app.ai")
public record AiProperties(
        @DefaultValue("") String apiKey,
        @DefaultValue("gemini-3.8-flash") String model,
        @DefaultValue("https://generativelanguage.googleapis.com") String baseUrl,
        @DefaultValue("20s") Duration timeout) {

    @Override
    public String toString() {
        return "AiProperties[model=" + model + ", configured=" + !apiKey.isBlank() + "]";
    }
}
