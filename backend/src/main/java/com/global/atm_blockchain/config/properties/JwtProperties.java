package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Base64 key that signs login tokens. */
@ConfigurationProperties("jwt")
public record JwtProperties(@DefaultValue("") String secret) {}
