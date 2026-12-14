package com.global.atm_blockchain.security;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.VaultProperties;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The keys for encrypted columns. A stored value starts with the version of the key that wrote
 * it ({@code v2:...}), so the key can be changed: the old one stays readable until every value
 * has been rewritten. Values with no version were written before versions existed, when the
 * key was used as typed rather than decoded from Base64.
 */
@Component
public class ColumnKeys {

    private static final Pattern VERSIONED = Pattern.compile("v(\\d{1,9}):(.*)");
    // Used only when no key is configured (local development). Shared by all instances.
    private static final ColumnCipher EPHEMERAL = ColumnCipher.ephemeral();

    private final int version;
    private final ColumnCipher current;
    /** For values carrying another version. */
    private final ColumnCipher previous;
    /** For values carrying no version. */
    private final ColumnCipher unversioned;

    public ColumnKeys(VaultProperties vault, AppProperties properties) {
        if (vault.keyVersion() < 1) {
            throw new IllegalStateException("VAULT_KEY_VERSION must be 1 or more");
        }
        version = vault.keyVersion();
        if (vault.aesKey().isBlank()) {
            if (properties.security().requireSecrets()) {
                throw new IllegalStateException("VAULT_AES_KEY is not set");
            }
            current = EPHEMERAL;
        } else {
            current = ColumnCipher.of(vault.aesKey()).orElseThrow(() -> new IllegalStateException(
                    "VAULT_AES_KEY must be Base64 of exactly 32 bytes (openssl rand -base64 32). "
                            + "To move from an older key, put that one in VAULT_AES_KEY_PREVIOUS."));
        }
        String old = vault.previousAesKey();
        previous = old.isBlank() ? null : ColumnCipher.of(old).orElse(null);
        unversioned = old.isBlank() ? null : ColumnCipher.ofCharacters(old).orElse(null);
        if (!old.isBlank() && previous == null && unversioned == null) {
            throw new IllegalStateException("VAULT_AES_KEY_PREVIOUS is not a key this application can have used");
        }
    }

    public String encrypt(String plain) {
        return "v" + version + ":" + current.encrypt(plain);
    }

    /** Reads a stored value with whichever key wrote it; empty if neither did. */
    public Optional<String> read(String stored) {
        Matcher value = VERSIONED.matcher(stored);
        if (!value.matches()) {
            return attempt(unversioned, stored);
        }
        boolean ours = Integer.parseInt(value.group(1)) == version;
        // The version says which key to try first; the other is tried in case it was not raised
        return attempt(ours ? current : previous, value.group(2))
                .or(() -> attempt(ours ? previous : current, value.group(2)));
    }

    /** True if the value is already written with the current key and version. */
    public boolean isCurrent(String stored) {
        Matcher value = VERSIONED.matcher(stored);
        return value.matches() && Integer.parseInt(value.group(1)) == version
                && attempt(current, value.group(2)).isPresent();
    }

    private static Optional<String> attempt(ColumnCipher cipher, String payload) {
        if (cipher == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(cipher.decrypt(payload));
        } catch (SecurityException notThisKey) {
            return Optional.empty();
        }
    }
}
