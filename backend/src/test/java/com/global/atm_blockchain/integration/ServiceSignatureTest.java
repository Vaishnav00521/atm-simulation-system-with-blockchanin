package com.global.atm_blockchain.integration;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The rules both services follow. The fixed example below is the same one the Cashflow Platform's
 * test uses, so that if the two ever read the rules differently one of them fails.
 */
class ServiceSignatureTest {

    /** Base64 of "0123456789abcdef0123456789abcdef". Only for tests. */
    static final String SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    static final byte[] BODY = "{\"hello\":\"world\"}".getBytes(StandardCharsets.UTF_8);
    static final String FIXED_SIGNATURE = "v1=f883dddc84af48727268e2b1efa277f51135475d10595a4af6ebda82d3d12560";

    @Test
    void theFixedExampleComesOutAsAgreed() {
        assertEquals("POST\n/api/v1/service/events\na=1&b=2\n1700000000\n"
                        + "93a23971a914e5eacbf0a8d25154cda309c3c1c72fbb9914d47c60f3cb681588",
                ServiceSignature.canonical("post", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY));
        assertEquals(FIXED_SIGNATURE,
                ServiceSignature.sign(SECRET, "POST", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY));
    }

    @Test
    void theOrderOfTheQueryDoesNotMatterButItsContentDoes() {
        assertEquals(ServiceSignature.sign(SECRET, "GET", "/p", "b=2&a=1", 5, null),
                ServiceSignature.sign(SECRET, "GET", "/p", "a=1&b=2", 5, null));
        assertNotEquals(ServiceSignature.sign(SECRET, "GET", "/p", "a=1&b=2", 5, null),
                ServiceSignature.sign(SECRET, "GET", "/p", "a=1&b=3", 5, null));
    }

    @Test
    void changingAnyPartOfTheRequestBreaksTheSignature() {
        long t = 1700000000L;
        assertTrue(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", t, BODY));
        assertFalse(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "PUT", "/api/v1/service/events", "b=2&a=1", t, BODY));
        assertFalse(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/other", "b=2&a=1", t, BODY));
        assertFalse(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "a=1", t, BODY));
        assertFalse(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", t + 1, BODY));
        assertFalse(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", t,
                "{\"hello\":\"worle\"}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aWrongOrMissingOrMalformedSecretOrSignatureIsNeverAMatch() {
        String other = java.util.Base64.getEncoder().encodeToString(new byte[32]);
        assertFalse(ServiceSignature.matches(other, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY));
        assertFalse(ServiceSignature.matches("", FIXED_SIGNATURE, "POST", "/p", "", 1, BODY));
        assertFalse(ServiceSignature.matches(null, FIXED_SIGNATURE, "POST", "/p", "", 1, BODY));
        assertFalse(ServiceSignature.matches("not base64 !!", FIXED_SIGNATURE, "POST", "/p", "", 1, BODY));
        assertFalse(ServiceSignature.matches(SECRET, null, "POST", "/p", "", 1, BODY));
        assertFalse(ServiceSignature.matches(SECRET, "v1=", "POST", "/p", "", 1, BODY));
        assertFalse(ServiceSignature.matches(SECRET, FIXED_SIGNATURE.substring(3), "POST", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY));
    }
}
