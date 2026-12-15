package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Listed here, not scanned, so that sliced web tests can import them too. */
@Configuration
@EnableConfigurationProperties({
        AppProperties.class,
        JwtProperties.class,
        VaultProperties.class,
        AiProperties.class,
        LedgerProperties.class,
        AuthProperties.class, WebAuthnProperties.class, RateLimitProperties.class,
        FraudProperties.class, AttackGuardProperties.class, ControlsProperties.class, IntegrationProperties.class
})
public class PropertiesConfig {}
