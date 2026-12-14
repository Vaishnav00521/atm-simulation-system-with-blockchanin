package com.global.atm_blockchain;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.VaultProperties;
import com.global.atm_blockchain.security.ColumnCipher;
import com.global.atm_blockchain.security.ColumnKeys;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The keys of the encrypted columns, and moving from one to the next. */
class EncryptionKeyTest {

    private static final String OLD_STYLE = "0123456789abcdef0123456789abcdef";
    private static final String FIRST = key();
    private static final String SECOND = key();

    private static String key() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static ColumnKeys keys(String current, int version, String previous) {
        AppProperties app = new AppProperties(new AppProperties.Cors(List.of()),
                new AppProperties.Features(false, false), new AppProperties.Security(true),
                new AppProperties.Network(List.of(), ""));
        return new ColumnKeys(new VaultProperties(current, version, previous), app);
    }

    @Test
    void aValueCarriesTheVersionOfItsKey() {
        ColumnKeys keys = keys(FIRST, 1, "");
        String stored = keys.encrypt("1234567890");

        assertTrue(stored.startsWith("v1:"), stored);
        assertTrue(ColumnCipher.looksEncrypted(stored));
        assertEquals(Optional.of("1234567890"), keys.read(stored));
        assertNotEquals(stored, keys.encrypt("1234567890"), "each value has its own nonce");
    }

    @Test
    void afterTheKeyChangesOldValuesAreStillReadUntilRewritten() {
        String stored = keys(FIRST, 1, "").encrypt("secret");
        ColumnKeys rotated = keys(SECOND, 2, FIRST);

        assertEquals(Optional.of("secret"), rotated.read(stored));
        assertFalse(rotated.isCurrent(stored));
        assertTrue(rotated.isCurrent(rotated.encrypt("secret")));
        assertEquals(Optional.empty(), keys(SECOND, 2, "").read(stored), "without the old key it is unreadable");
    }

    @Test
    void valuesWrittenBeforeVersionsAreReadWithTheOldCharactersAsKey() {
        String stored = ColumnCipher.ofCharacters(OLD_STYLE).orElseThrow().encrypt("JBSWY3DPEHPK3PXP");

        assertEquals(Optional.of("JBSWY3DPEHPK3PXP"), keys(FIRST, 1, OLD_STYLE).read(stored));
        assertEquals(Optional.empty(), keys(FIRST, 1, "").read(stored));
    }

    @Test
    void aChangedValueIsNotRead() {
        ColumnKeys keys = keys(FIRST, 1, "");
        byte[] payload = Base64.getDecoder().decode(keys.encrypt("secret").substring(3));

        // One bit anywhere: in the nonce, the ciphertext or the tag
        for (int at = 0; at < payload.length; at++) {
            byte[] changed = payload.clone();
            changed[at] ^= 1;
            assertEquals(Optional.empty(), keys.read("v1:" + Base64.getEncoder().encodeToString(changed)),
                    "byte " + at);
        }
    }

    @Test
    void onlyABase64KeyOf256BitsIsAccepted() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        for (String refused : new String[]{OLD_STYLE, shortKey, "not base64 at all!"}) {
            IllegalStateException error = assertThrows(IllegalStateException.class, () -> keys(refused, 1, ""));
            assertTrue(error.getMessage().contains("Base64 of exactly 32 bytes"), error.getMessage());
            assertFalse(error.getMessage().contains(refused), "the key must not be repeated in the message");
        }
        assertThrows(IllegalStateException.class, () -> keys(FIRST, 0, ""));
        assertThrows(IllegalStateException.class, () -> keys(FIRST, 1, "too-short"));
    }
}
