package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AuthProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;

/**
 * The refresh token travels only in a cookie that page scripts cannot read. Beside it is a
 * CSRF token, readable by the app's own pages and tied to the session, which requests using
 * the refresh cookie must repeat in a header. Another site can neither read it nor forge it.
 */
@Component
public class RefreshCookies {

    public static final String NAME = "atm_refresh";
    public static final String CSRF_COOKIE = "atm_csrf";
    public static final String CSRF_HEADER = "X-CSRF-Token";

    private final AuthProperties properties;
    private final JwtUtil jwtUtil;

    public RefreshCookies(AuthProperties properties, JwtUtil jwtUtil) {
        this.properties = properties;
        this.jwtUtil = jwtUtil;
    }

    public Optional<String> read(HttpServletRequest request) {
        return request.getCookies() == null ? Optional.empty() : Arrays.stream(request.getCookies())
                .filter(cookie -> NAME.equals(cookie.getName()))
                .map(cookie -> cookie.getValue())
                .findFirst();
    }

    public void write(HttpServletResponse response, String refreshToken, LocalDateTime expires) {
        Duration maxAge = Duration.between(LocalDateTime.now(), expires);
        add(response, NAME, refreshToken, "/api/auth", true, maxAge);
        add(response, CSRF_COOKIE, csrfToken(refreshToken), "/", false, maxAge);
    }

    public void clear(HttpServletResponse response) {
        add(response, NAME, "", "/api/auth", true, Duration.ZERO);
        add(response, CSRF_COOKIE, "", "/", false, Duration.ZERO);
    }

    /** Refuses a request that does not repeat the CSRF token of the session in its refresh cookie. */
    public void requireCsrfToken(HttpServletRequest request, String refreshToken) {
        String presented = request.getHeader(CSRF_HEADER);
        if (presented == null || !MessageDigest.isEqual(csrfToken(refreshToken).getBytes(StandardCharsets.UTF_8),
                presented.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Missing or wrong " + CSRF_HEADER + " header");
        }
    }

    // The part before the dot names the session and stays the same when the token is replaced
    private String csrfToken(String refreshToken) {
        int dot = refreshToken.indexOf('.');
        String session = dot < 0 ? refreshToken : refreshToken.substring(0, dot);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(jwtUtil.keyedHash("csrf|" + session));
    }

    private void add(HttpServletResponse response, String name, String value, String path, boolean httpOnly,
                     Duration maxAge) {
        AuthProperties.Cookie cookie = properties.cookie();
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name, value)
                .httpOnly(httpOnly)
                .secure(cookie.secure())
                .sameSite(cookie.sameSite())
                .partitioned(cookie.partitioned())
                .path(path)
                .maxAge(maxAge)
                .build()
                .toString());
    }
}
