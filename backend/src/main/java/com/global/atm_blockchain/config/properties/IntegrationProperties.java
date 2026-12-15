package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.util.Base64;

/**
 * The link to the Cashflow Platform. Off unless switched on; on but missing an address or a secret
 * it stays idle and says so on the health endpoint instead of stopping the bank.
 *
 * @param enabled                    the switch; off, the endpoints answer 404 and nothing is queued
 * @param cashflowServiceUrl         address of the Cashflow API, used only for calls to /api/v1/service/**
 * @param bankToCashflowSecret       signs what this service sends (base64, at least 32 bytes)
 * @param cashflowToBankSecret       checks what the Cashflow Platform sends
 * @param cashflowToBankSecretPrevious the old one, while the secret is being changed
 * @param maxAttempts                tries before an event goes to the dead letters
 * @param reconcileCron              when yesterday is compared with what the Cashflow Platform holds
 * @param allowPlainHttp             lets production call a plain http address; only for a private network such as
 *                                   the local Docker network, never across the internet
 */
@ConfigurationProperties("app.integration")
public record IntegrationProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String cashflowServiceUrl,
        @DefaultValue("") String bankToCashflowSecret,
        @DefaultValue("") String cashflowToBankSecret,
        @DefaultValue("") String cashflowToBankSecretPrevious,
        @DefaultValue("8") int maxAttempts,
        @DefaultValue("0 0 2 * * *") String reconcileCron,
        @DefaultValue("false") boolean allowPlainHttp) {

    public static final int MIN_SECRET_BYTES = 32;

    /** On, with an address and both secrets in a usable form. */
    public boolean configured() {
        return enabled && validAddress() && usable(bankToCashflowSecret) && usable(cashflowToBankSecret);
    }

    public boolean validAddress() {
        try {
            URI uri = URI.create(cashflowServiceUrl);
            return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public boolean usable(String secret) {
        try {
            return secret != null && Base64.getDecoder().decode(secret.trim()).length >= MIN_SECRET_BYTES;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
