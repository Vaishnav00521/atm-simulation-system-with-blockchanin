package com.global.atm_blockchain.util;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.JwtProperties;
import io.jsonwebtoken.SignatureAlgorithm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.jsonwebtoken.Claims;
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

@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);

    private final Key signingKey;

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
    }

    private Key getSigningKey() {
        return signingKey;
    }

    /** Who an access token speaks for, and in which session. */
    public record AccessClaims(String username, String sessionId) {}

    public String generateToken(String username, String sessionId, Duration lifetime) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject(username)
                .claim("sid", sessionId)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + lifetime.toMillis()))
                .signWith(getSigningKey())
                .compact();
    }

    /** Throws if the token is forged, expired or names no session. */
    public AccessClaims parse(String token) {
        Claims claims = Jwts.parserBuilder().setSigningKey(getSigningKey()).build().parseClaimsJws(token).getBody();
        String sessionId = claims.get("sid", String.class);
        if (claims.getSubject() == null || sessionId == null) {
            throw new MalformedJwtException("Not an access token");
        }
        return new AccessClaims(claims.getSubject(), sessionId);
    }

    /** HMAC under the signing key, for values that must be stable but unguessable. */
    public byte[] keyedHash(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey.getEncoded(), "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
