package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.JwtProperties;
import io.jsonwebtoken.SignatureAlgorithm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.io.Serializer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.time.Duration;
import java.util.Date;
import java.util.Map;
import java.util.ServiceLoader;

@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);

    private static final String ISSUER = "global-atm";
    private static final String AUDIENCE = "global-atm-api";

    private final Key signingKey;
    // Made once. Without these the library searches the application's files for its JSON code
    // every time, and requests queue on each other to do it.
    private final JwtParser parser;
    private final Serializer<Map<String, ?>> json = loadJson();

    public JwtUtil(JwtProperties jwt, AppProperties properties) {
        String secretKey = jwt.secret();
        if (secretKey.isBlank()) {
            if (properties.security().requireSecrets()) {
                throw new IllegalStateException("JWT_SECRET is not set");
            }
            log.warn("JWT_SECRET is not set. Using a random key: logins will not survive a restart.");
            signingKey = Keys.secretKeyFor(SignatureAlgorithm.HS512);
        } else {
            signingKey = Keys.hmacShaKeyFor(io.jsonwebtoken.io.Decoders.BASE64.decode(secretKey));
        }
        parser = Jwts.parserBuilder().setSigningKey(signingKey)
                .requireIssuer(ISSUER).requireAudience(AUDIENCE).build();
    }

    @SuppressWarnings("unchecked")
    private static Serializer<Map<String, ?>> loadJson() {
        return ServiceLoader.load(Serializer.class).findFirst()
                .orElseThrow(() -> new IllegalStateException("No JSON library for tokens"));
    }

    private Key getSigningKey() {
        return signingKey;
    }

    /** Who an access token speaks for, and in which session. */
    public record AccessClaims(String username, String sessionId) {}

    public String generateToken(String username, String sessionId, Duration lifetime) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .serializeToJsonWith(json)
                .setIssuer(ISSUER)
                .setAudience(AUDIENCE)
                .setSubject(username)
                .claim("sid", sessionId)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + lifetime.toMillis()))
                .signWith(getSigningKey())
                .compact();
    }

    /** Throws if the token is forged, expired or names no session. */
    public AccessClaims parse(String token) {
        Claims claims = parser.parseClaimsJws(token).getBody();
        String sessionId = claims.get("sid", String.class);
        if (claims.getSubject() == null || sessionId == null) {
            throw new MalformedJwtException("Not an access token");
        }
        return new AccessClaims(claims.getSubject(), sessionId);
    }

    /** HMAC under the signing key, for values that must be stable but unguessable. */
    public byte[] keyedHash(String value) {
        try {
            // A key of its own, derived from the signing key, so that one key never serves two purposes
            byte[] key = hmac(signingKey.getEncoded(), "keyed-hash-v1");
            return hmac(key, value);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, String value) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }
}
