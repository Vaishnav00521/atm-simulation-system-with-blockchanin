package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * @param rpId    the domain passkeys belong to: the frontend's host name, or a parent of it
 * @param origins the exact frontend origins allowed to use them
 */
@ConfigurationProperties("app.webauthn")
public record WebAuthnProperties(
        @DefaultValue("localhost") String rpId,
        @DefaultValue("Global ATM") String rpName,
        @DefaultValue({"http://localhost:5173", "http://localhost:4173"}) List<String> origins) {}
