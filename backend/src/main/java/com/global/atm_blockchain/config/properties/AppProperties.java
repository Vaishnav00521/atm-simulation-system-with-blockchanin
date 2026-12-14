package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/** Settings under <code>app.*</code>. */
@ConfigurationProperties("app")
public record AppProperties(
        @DefaultValue Cors cors,
        @DefaultValue Features features,
        @DefaultValue Security security,
        @DefaultValue Network network) {

    /** Frontends allowed to call the API and open the live-update socket. */
    public record Cors(@DefaultValue List<String> allowedOrigins) {}

    /**
     * Both make money that is not backed by anything: demoBalances gives it to every new
     * account, demoDeposits lets anyone add more by asking.
     */
    public record Features(@DefaultValue("false") boolean demoBalances,
                           @DefaultValue("false") boolean demoDeposits) {}

    /** requireSecrets stops startup when a secret is missing instead of using a random one. */
    public record Security(@DefaultValue("false") boolean requireSecrets) {}

    /**
     * Proxies (CIDR ranges) whose X-Forwarded-For header is believed. proxySecret is what the
     * web host's rewrite sends to show that the visitor's address it names can be believed.
     */
    public record Network(@DefaultValue List<String> trustedProxies, @DefaultValue("") String proxySecret) {}
}
