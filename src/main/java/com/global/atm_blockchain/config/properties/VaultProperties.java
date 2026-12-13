package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AES key for encrypted database columns.
 *
 * @param previousAesKey set only while changing keys: values written with it are
 *                       re-encrypted with {@code aesKey} at startup
 */
@ConfigurationProperties("vault")
public record VaultProperties(@DefaultValue("") String aesKey, @DefaultValue("") String previousAesKey) {}
