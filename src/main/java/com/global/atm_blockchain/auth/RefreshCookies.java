package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AuthProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Optional;

/** The refresh token travels only in this cookie, which page scripts cannot read. */
@Component
public class RefreshCookies {

    public static final String NAME = "atm_refresh";

    private final AuthProperties properties;

    public RefreshCookies(AuthProperties properties) {
        this.properties = properties;
    }

    public Optional<String> read(HttpServletRequest request) {
        return request.getCookies() == null ? Optional.empty() : Arrays.stream(request.getCookies())
                .filter(cookie -> NAME.equals(cookie.getName()))
                .map(cookie -> cookie.getValue())
                .findFirst();
    }

    public void write(HttpServletResponse response, String refreshToken, LocalDateTime expires) {
        add(response, refreshToken, Duration.between(LocalDateTime.now(), expires));
    }

    public void clear(HttpServletResponse response) {
        add(response, "", Duration.ZERO);
    }

    private void add(HttpServletResponse response, String value, Duration maxAge) {
        AuthProperties.Cookie cookie = properties.cookie();
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(cookie.secure())
                .sameSite(cookie.sameSite())
                .partitioned(cookie.partitioned())
                .path("/api/auth")
                .maxAge(maxAge)
                .build()
                .toString());
    }
}
