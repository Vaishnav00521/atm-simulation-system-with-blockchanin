package com.global.atm_blockchain.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Encrypts sensitive columns with AES-GCM before they reach the database, and detects
 * tampering when reading them back.
 */
// @Component makes Spring build this at startup, so a missing or bad key stops the app.
// Without it Hibernate ignores the failure and builds the converter without its key.
@Component
@Converter
public class AuthenticatedEncryptionEngine implements AttributeConverter<String, String> {

    private static final Logger log = LoggerFactory.getLogger(AuthenticatedEncryptionEngine.class);

    private final ColumnKeys keys;

    public AuthenticatedEncryptionEngine(ColumnKeys keys) {
        this.keys = keys;
    }

    @Override
    public String convertToDatabaseColumn(String rawData) {
        if (rawData == null || rawData.isEmpty()) return null;
        return keys.current().encrypt(rawData);
    }

    @Override
    public String convertToEntityAttribute(String encryptedData) {
        if (encryptedData == null || encryptedData.isEmpty()) return null;
        return keys.read(encryptedData).orElseThrow(() -> {
            // This is a CRITICAL security event - log it and alert ops.
            log.error("Ciphertext integrity check failed: the database may have been tampered with, or the key changed");
            return new SecurityException("Ciphertext integrity verification failed. Potential tampering detected.");
        });
    }
}
