package app.cashflow.auth;

import app.cashflow.config.AppProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Random tokens and the hashes of them that are stored. */
@Component
public class Secrets {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] pepper;

    public Secrets(AppProperties properties, Environment environment) {
        boolean production = environment.acceptsProfiles(Profiles.of("prod"));
        String configured = properties.otp().pepper();
        if (production && configured.length() < 32) {
            throw new IllegalStateException("OTP_PEPPER must be set to at least 32 characters");
        }
        // Showing the code lets anyone sign in as any number, so it is for this computer only
        if (properties.otp().expose() && !isThisComputer(properties.publicUrl())) {
            throw new IllegalStateException("app.otp.expose must be off unless app.public-url is on localhost");
        }
        AppProperties.Sms sms = properties.sms();
        if (production && !properties.otp().expose() && sms.url().isEmpty()) {
            throw new IllegalStateException("Nobody could sign in: set SMS_URL and its settings (see DEPLOY.md)");
        }
        if (!sms.url().isEmpty()) {
            if (!sms.url().startsWith("https://") && !isThisComputer(sms.url())) {
                throw new IllegalStateException("app.sms.url must use https");
            }
            if (!sms.body().contains("{mobile}") || !sms.body().contains("{code}")) {
                throw new IllegalStateException("app.sms.body must contain {mobile} and {code}");
            }
        }
        this.pepper = configured.isEmpty()
                ? token().getBytes(StandardCharsets.UTF_8)
                : configured.getBytes(StandardCharsets.UTF_8);
    }

    private static boolean isThisComputer(String url) {
        String host = URI.create(url).getHost();
        return "localhost".equals(host) || "127.0.0.1".equals(host);
    }

    public static String token() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String code() {
        return "%06d".formatted(RANDOM.nextInt(1_000_000));
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Six digits are quick to guess from a stolen hash, so a secret key is mixed in. */
    public String codeHash(String phone, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(pepper, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((phone + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
