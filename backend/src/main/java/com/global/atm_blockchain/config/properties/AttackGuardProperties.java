package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Shutting out attacking addresses; see AttackGuard.
 *
 * @param strikes  so many within the window block the address; 0 switches blocking off
 * @param window   the time the strikes are counted over
 * @param block    how long the first block lasts; each further one is twice as long
 * @param maxBlock the longest a block lasts
 */
@ConfigurationProperties("app.attack-guard")
public record AttackGuardProperties(
        @DefaultValue("20") int strikes,
        @DefaultValue("10m") Duration window,
        @DefaultValue("15m") Duration block,
        @DefaultValue("24h") Duration maxBlock) {}
