package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;

/** Where secrets are required (production), the other service must be reached over HTTPS. */
@Component
public class IntegrationStartupCheck {

    private static final Logger log = LoggerFactory.getLogger(IntegrationStartupCheck.class);

    private final IntegrationProperties properties;
    private final boolean production;

    @Autowired
    public IntegrationStartupCheck(IntegrationProperties properties, AppProperties app) {
        this(properties, app.security().requireSecrets());
    }

    IntegrationStartupCheck(IntegrationProperties properties, boolean production) {
        this.properties = properties;
        this.production = production;
    }

    @PostConstruct
    void check() {
        if (!properties.enabled()) {
            return;
        }
        if (!properties.configured()) {
            // Not fatal: the bank still works, and /api/v1/health says MISCONFIGURED
            log.warn("The connection to the Cashflow Platform is on but not set up: an address and both secrets "
                    + "(base64, at least 32 bytes) are needed. It will stay idle.");
            return;
        }
        boolean https = "https".equals(URI.create(properties.cashflowServiceUrl()).getScheme());
        if (production && !https) {
            if (!properties.allowPlainHttp()) {
                throw new IllegalStateException("CASHFLOW_SERVICE_URL must be an https address in production.");
            }
            // The signature protects the calls, but not from being read on the way
            log.warn("The Cashflow Platform is reached over plain http (INTEGRATION_ALLOW_PLAIN_HTTP). "
                    + "Use this only on a private network.");
        }
    }
}
