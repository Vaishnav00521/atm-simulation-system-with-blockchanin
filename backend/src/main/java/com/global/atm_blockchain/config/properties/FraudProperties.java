package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * When a fraud alert is raised.
 *
 * @param largeAmount      money leaving an account in one payment, from this much up
 * @param repeatedFailures this many refused attempts for one account
 * @param failureWindow    within this time
 */
@ConfigurationProperties("app.fraud")
public record FraudProperties(@DefaultValue("25000.00") BigDecimal largeAmount,
                              @DefaultValue("5") int repeatedFailures,
                              @DefaultValue("15m") Duration failureWindow) {}
