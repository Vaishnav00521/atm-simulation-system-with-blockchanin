package com.global.atm_blockchain.security;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

/**
 * AES-256-GCM for one database column value: Base64 of a random 12-byte IV followed by
 * the ciphertext and its 16-byte authentication tag.
 */
public final class ColumnCipher {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    /** IV, tag and at least one byte of data. */
    private static final int SHORTEST_PAYLOAD = IV_BYTES + TAG_BITS / 8 + 1;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKey key;

    private ColumnCipher(byte[] key) {
        this.key = new SecretKeySpec(key, "AES");
    }

    /** A 256-bit key written as Base64; empty if the text is not one. */
    public static Optional<ColumnCipher> of(String base64Key) {
        try {
            byte[] bytes = Base64.getDecoder().decode(base64Key.strip());
            return bytes.length == 32 ? Optional.of(new ColumnCipher(bytes)) : Optional.empty();
        } catch (IllegalArgumentException notBase64) {
            return Optional.empty();
        }
    }

    /** The form used before keys were Base64: the characters typed were the key. Only for reading old values. */
    public static Optional<ColumnCipher> ofCharacters(String key) {
        byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
        return bytes.length == 16 || bytes.length == 24 || bytes.length == 32
                ? Optional.of(new ColumnCipher(bytes))
                : Optional.empty();
    }

    /** A key that lasts as long as the process; only for throwaway databases. */
    static ColumnCipher ephemeral() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return new ColumnCipher(bytes);
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new SecurityException("Column encryption failed", e);
        }
    }

    /** @throws SecurityException if this key did not write the value, or it was changed */
    public String decrypt(String stored) {
        try {
            byte[] payload = Base64.getDecoder().decode(stored);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES));
            return new String(cipher.doFinal(payload, IV_BYTES, payload.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new SecurityException("Ciphertext integrity verification failed", e);
        }
    }

    /** False for the short plain values written before columns were encrypted. */
    public static boolean looksEncrypted(String stored) {
        try {
            return Base64.getDecoder().decode(stored.replaceFirst("^v\\d{1,9}:", "")).length >= SHORTEST_PAYLOAD;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
