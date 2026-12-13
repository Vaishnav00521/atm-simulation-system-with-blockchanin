package com.global.atm_blockchain.security;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.VaultProperties;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** The keys for encrypted columns: the current one and, while rotating, the one before. */
@Component
public class ColumnKeys {

    // Used only when no key is configured (local in-memory database). Shared by all instances.
    private static final ColumnCipher EPHEMERAL = ColumnCipher.ephemeral();

    private final ColumnCipher current;
    private final ColumnCipher previous;

    public ColumnKeys(VaultProperties vault, AppProperties properties) {
        if (vault.aesKey().isBlank()) {
            if (properties.security().requireSecrets()) {
                throw new IllegalStateException("VAULT_AES_KEY is not set");
            }
            current = EPHEMERAL;
        } else {
            current = ColumnCipher.of(vault.aesKey(), "VAULT_AES_KEY");
        }
        previous = vault.previousAesKey().isBlank()
                ? null
                : ColumnCipher.of(vault.previousAesKey(), "VAULT_AES_KEY_PREVIOUS");
    }

    public ColumnCipher current() {
        return current;
    }

    public Optional<ColumnCipher> previous() {
        return Optional.ofNullable(previous);
    }

    /** Reads a stored value with whichever key wrote it; empty if neither did. */
    public Optional<String> read(String stored) {
        try {
            return Optional.of(current.decrypt(stored));
        } catch (SecurityException notCurrent) {
            if (previous != null) {
                try {
                    return Optional.of(previous.decrypt(stored));
                } catch (SecurityException notPrevious) {
                    return Optional.empty();
                }
            }
            return Optional.empty();
        }
    }
}
