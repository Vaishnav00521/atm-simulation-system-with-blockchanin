package app.cashflow.bank;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The same fixed example the Demo Bank's test uses (ServiceSignatureTest there): if the two services
 * ever read the signing rules differently, one of them fails.
 */
class ServiceSignatureTest {

    /** Base64 of "0123456789abcdef0123456789abcdef". Only for tests. */
    static final String SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    static final byte[] BODY = "{\"hello\":\"world\"}".getBytes(StandardCharsets.UTF_8);
    static final String FIXED_SIGNATURE = "v1=f883dddc84af48727268e2b1efa277f51135475d10595a4af6ebda82d3d12560";

    @Test
    void theFixedExampleComesOutAsAgreed() {
        assertThat(ServiceSignature.canonical("post", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY))
                .isEqualTo("POST\n/api/v1/service/events\na=1&b=2\n1700000000\n"
                        + "93a23971a914e5eacbf0a8d25154cda309c3c1c72fbb9914d47c60f3cb681588");
        assertThat(ServiceSignature.sign(SECRET, "POST", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY))
                .isEqualTo(FIXED_SIGNATURE);
    }

    @Test
    void changingAnyPartOfTheRequestBreaksTheSignature() {
        long t = 1700000000L;
        assertThat(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", t, BODY)).isTrue();
        assertThat(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "PUT", "/api/v1/service/events", "b=2&a=1", t, BODY)).isFalse();
        assertThat(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/other", "b=2&a=1", t, BODY)).isFalse();
        assertThat(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "a=1", t, BODY)).isFalse();
        assertThat(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", t + 1, BODY)).isFalse();
        assertThat(ServiceSignature.matches(SECRET, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", t,
                "{\"hello\":\"worle\"}".getBytes(StandardCharsets.UTF_8))).isFalse();
    }

    @Test
    void aWrongOrMissingOrMalformedSecretOrSignatureIsNeverAMatch() {
        String other = Base64.getEncoder().encodeToString(new byte[32]);
        assertThat(ServiceSignature.matches(other, FIXED_SIGNATURE, "POST", "/api/v1/service/events", "b=2&a=1", 1700000000L, BODY)).isFalse();
        assertThat(ServiceSignature.matches("", FIXED_SIGNATURE, "POST", "/p", "", 1, BODY)).isFalse();
        assertThat(ServiceSignature.matches(null, FIXED_SIGNATURE, "POST", "/p", "", 1, BODY)).isFalse();
        assertThat(ServiceSignature.matches("not base64 !!", FIXED_SIGNATURE, "POST", "/p", "", 1, BODY)).isFalse();
        assertThat(ServiceSignature.matches(SECRET, null, "POST", "/p", "", 1, BODY)).isFalse();
        assertThat(ServiceSignature.matches(SECRET, "v1=", "POST", "/p", "", 1, BODY)).isFalse();
    }
}
