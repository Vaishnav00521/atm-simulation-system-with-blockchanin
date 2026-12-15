package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Requests allowed per minute unless stated; see RateLimits for what each one covers. */
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(
        @DefaultValue("5") int credentialsPerIp,
        @DefaultValue("12") int passkeysPerIp,
        @DefaultValue("10") int precheckPerIp,
        @DefaultValue("30") int paymentsPerIp,
        @DefaultValue("20") int paymentsPerAccount,
        @DefaultValue("120") int requestsPerIp,
        @DefaultValue("120") int requestsPerAccount,
        @DefaultValue("10") int failedLoginsPerAccountPer15Minutes,
        @DefaultValue("5") int codeAttemptsPerAccountPer5Minutes,
        @DefaultValue("300") int allRequestsPerIp,
        @DefaultValue("20") int registrationsPerIpPerDay,
        @DefaultValue("500") int registrationsPerDay,
        @DefaultValue("100") int aiPerAccountPerDay,
        @DefaultValue("1000") int aiPerDay,
        @DefaultValue("10") int exportsPerAccount,
        @DefaultValue("20") int otpPerIp,
        @DefaultValue("10") int otpPerAccount,
        // The other service, from one address, many events at a time
        @DefaultValue("600") int servicePerIp) {}
