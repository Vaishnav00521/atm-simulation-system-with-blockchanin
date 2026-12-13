package com.global.atm_blockchain.service;

import com.warrenstrange.googleauth.GoogleAuthenticator;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.OptionalLong;

/** RFC 6238 time-based codes, as Google Authenticator and similar apps make them. */
@Service
public class TotpService {

    private static final long STEP_MILLIS = 30_000;

    private final GoogleAuthenticator gAuth = new GoogleAuthenticator();

    /** A new Base32 secret, to be stored encrypted. */
    public String generateSecret() {
        return gAuth.createCredentials().getKey();
    }

    /** The otpauth:// URI that authenticator apps read from a QR code. */
    public String getQrCodeUri(String username, String secret) {
        String encodedUser = URLEncoder.encode(username, StandardCharsets.UTF_8);
        return String.format("otpauth://totp/GlobalATM:%s?secret=%s&issuer=GlobalATM&algorithm=SHA1&digits=6&period=30",
                encodedUser, secret);
    }

    /**
     * The time step the code belongs to, allowing one step of clock drift either way.
     * The caller records it, so that the same code cannot be accepted twice.
     */
    public OptionalLong matchingStep(String secret, int code) {
        long now = System.currentTimeMillis() / STEP_MILLIS;
        for (long step = now - 1; step <= now + 1; step++) {
            if (gAuth.getTotpPassword(secret, step * STEP_MILLIS) == code) {
                return OptionalLong.of(step);
            }
        }
        return OptionalLong.empty();
    }
}
