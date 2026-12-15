package com.global.atm_blockchain.integration;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

/**
 * How one service proves a call to the other (docs/INTEGRATION.md, section 6). The same rules are
 * written in the Cashflow Platform; both are tested against the same fixed example.
 *
 * <pre>
 * canonical = METHOD \n path \n query (sorted) \n timestamp \n hex(SHA-256(body))
 * signature = "v1=" + hex(HMAC-SHA256(secret, canonical))
 * </pre>
 */
public final class ServiceSignature {

    public static final String VERSION_PREFIX = "v1=";
    /** A request this far from the receiver's clock is refused, which limits replay. */
    public static final long MAX_SKEW_SECONDS = 300;

    private ServiceSignature() {}

    /** The query as received, split at "&", sorted, and joined again. Empty for none. */
    public static String sortedQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        String[] parts = Arrays.stream(rawQuery.split("&")).filter(part -> !part.isEmpty()).toArray(String[]::new);
        Arrays.sort(parts);
        return String.join("&", parts);
    }

    public static String canonical(String method, String path, String rawQuery, long timestamp, byte[] body) {
        return method.toUpperCase(java.util.Locale.ROOT) + "\n" + path + "\n" + sortedQuery(rawQuery) + "\n"
                + timestamp + "\n" + HexFormat.of().formatHex(sha256(body == null ? new byte[0] : body));
    }

    public static String sign(String base64Secret, String method, String path, String rawQuery, long timestamp,
                              byte[] body) {
        return VERSION_PREFIX + HexFormat.of().formatHex(
                hmac(Base64.getDecoder().decode(base64Secret.trim()),
                        canonical(method, path, rawQuery, timestamp, body)));
    }

    /** Compares in constant time. A malformed secret or signature is simply not a match. */
    public static boolean matches(String base64Secret, String provided, String method, String path,
                                  String rawQuery, long timestamp, byte[] body) {
        if (base64Secret == null || base64Secret.isBlank() || provided == null) {
            return false;
        }
        try {
            String expected = sign(base64Secret, method, path, rawQuery, timestamp, body);
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                    provided.getBytes(StandardCharsets.UTF_8));
        } catch (IllegalArgumentException malformedSecret) {
            return false;
        }
    }

    private static byte[] hmac(byte[] key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
