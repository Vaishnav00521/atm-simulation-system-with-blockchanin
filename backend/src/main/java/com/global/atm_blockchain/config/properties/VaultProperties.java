package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AES-256 key for encrypted database columns.
 *
 * @param aesKey         Base64 of 32 random bytes
 * @param keyVersion     stored with every value; raise it when the key changes
 * @param previousAesKey set only while changing keys: values written with it are
 *                       re-encrypted with {@code aesKey} at startup
 */
@ConfigurationProperties("vault")
public record VaultProperties(@DefaultValue("") String aesKey, @DefaultValue("1") int keyVersion,
                              @DefaultValue("") String previousAesKey) {}
