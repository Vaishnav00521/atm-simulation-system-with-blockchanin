package com.global.atm_blockchain.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One passkey, made and used the way a browser and authenticator would: ES256, with
 * "none" attestation. The fields let a test behave badly.
 */
public final class SoftwareAuthenticator {

    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte USER_PRESENT = 0x01;
    private static final byte USER_VERIFIED = 0x04;
    private static final byte HAS_CREDENTIAL = 0x40;

    public String origin = "http://localhost:5173";
    public boolean verifiesUser = true;
    public int signCount = 0;

    private final KeyPair keys;
    private final byte[] credentialId = new byte[32];
    private String userHandle;

    public SoftwareAuthenticator() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        keys = generator.generateKeyPair();
        new SecureRandom().nextBytes(credentialId);
    }

    public String id() {
        return BASE64.encodeToString(credentialId);
    }

    /** What navigator.credentials.create would return for these options. */
    public String create(JsonNode options) throws Exception {
        userHandle = options.at("/publicKey/user/id").asText();
        byte[] clientData = clientData("webauthn.create", options);

        ByteArrayOutputStream authData = authData((byte) (flags() | HAS_CREDENTIAL));
        authData.writeBytes(new byte[16]); // AAGUID
        authData.writeBytes(ByteBuffer.allocate(2).putShort((short) credentialId.length).array());
        authData.writeBytes(credentialId);
        authData.writeBytes(coseKey());

        Map<Object, Object> attestation = new LinkedHashMap<>();
        attestation.put("fmt", "none");
        attestation.put("attStmt", Map.of());
        attestation.put("authData", authData.toByteArray());

        return response(Map.of(
                "attestationObject", BASE64.encodeToString(cbor(attestation)),
                "clientDataJSON", BASE64.encodeToString(clientData)));
    }

    /** What navigator.credentials.get would return for these options. */
    public String get(JsonNode options) throws Exception {
        byte[] clientData = clientData("webauthn.get", options);
        byte[] authData = authData(flags()).toByteArray();

        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(keys.getPrivate());
        signature.update(authData);
        signature.update(MessageDigest.getInstance("SHA-256").digest(clientData));

        return response(Map.of(
                "authenticatorData", BASE64.encodeToString(authData),
                "clientDataJSON", BASE64.encodeToString(clientData),
                "signature", BASE64.encodeToString(signature.sign()),
                "userHandle", userHandle));
    }

    private byte flags() {
        return (byte) (USER_PRESENT | (verifiesUser ? USER_VERIFIED : 0));
    }

    private ByteArrayOutputStream authData(byte flags) throws Exception {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.writeBytes(MessageDigest.getInstance("SHA-256").digest("localhost".getBytes(StandardCharsets.UTF_8)));
        data.write(flags);
        data.writeBytes(ByteBuffer.allocate(4).putInt(signCount).array());
        return data;
    }

    private byte[] clientData(String type, JsonNode options) throws Exception {
        return JSON.writeValueAsBytes(Map.of(
                "type", type,
                "challenge", options.at("/publicKey/challenge").asText(),
                "origin", origin,
                "crossOrigin", false));
    }

    private String response(Map<String, String> fields) throws Exception {
        return JSON.writeValueAsString(Map.of(
                "type", "public-key",
                "id", id(),
                "rawId", id(),
                "response", fields,
                "clientExtensionResults", Map.of()));
    }

    private byte[] coseKey() {
        ECPublicKey key = (ECPublicKey) keys.getPublic();
        Map<Object, Object> cose = new LinkedHashMap<>();
        cose.put(1, 2);   // key type: elliptic curve
        cose.put(3, -7);  // algorithm: ES256
        cose.put(-1, 1);  // curve: P-256
        cose.put(-2, unsigned32(key.getW().getAffineX()));
        cose.put(-3, unsigned32(key.getW().getAffineY()));
        return cbor(cose);
    }

    private static byte[] unsigned32(BigInteger value) {
        byte[] bytes = value.toByteArray();
        if (bytes.length >= 32) {
            return Arrays.copyOfRange(bytes, bytes.length - 32, bytes.length);
        }
        byte[] padded = new byte[32];
        System.arraycopy(bytes, 0, padded, 32 - bytes.length, bytes.length);
        return padded;
    }

    /* Just enough CBOR (RFC 8949) for the structures above. */
    private static byte[] cbor(Object value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (value instanceof Integer number) {
            head(out, number >= 0 ? 0 : 1, number >= 0 ? number : -1 - number);
        } else if (value instanceof byte[] bytes) {
            head(out, 2, bytes.length);
            out.writeBytes(bytes);
        } else if (value instanceof String text) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            head(out, 3, bytes.length);
            out.writeBytes(bytes);
        } else if (value instanceof Map<?, ?> map) {
            head(out, 5, map.size());
            map.forEach((key, entry) -> {
                out.writeBytes(cbor(key));
                out.writeBytes(cbor(entry));
            });
        } else {
            throw new IllegalArgumentException("Cannot encode " + value);
        }
        return out.toByteArray();
    }

    private static void head(ByteArrayOutputStream out, int type, int length) {
        if (length < 24) {
            out.write(type << 5 | length);
        } else if (length < 256) {
            out.write(type << 5 | 24);
            out.write(length);
        } else {
            out.write(type << 5 | 25);
            out.write(length >> 8);
            out.write(length);
        }
    }
}
