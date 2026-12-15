package com.global.atm_blockchain.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.common.Problems;
import com.global.atm_blockchain.config.properties.RateLimitProperties;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.security.Principal;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Limits requests per address and, once signed in, per account. */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration DAY = Duration.ofDays(1);

    private final RateLimits limits;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;
    private final UrlPathHelper paths = new UrlPathHelper();

    public RateLimitInterceptor(RateLimits limits, ClientIpResolver clientIpResolver, ObjectMapper objectMapper) {
        this.limits = limits;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        // Decoded path, so that "%6Cogin" is counted the same as "login"
        String path = paths.getPathWithinApplication(request);
        String ip = RateLimits.addressKey(clientIpResolver.resolve(request));
        RateLimitProperties allowed = limits.properties();
        Principal principal = request.getUserPrincipal();
        String account = principal == null ? null : principal.getName().toLowerCase(Locale.ROOT);
        boolean post = "POST".equals(request.getMethod());

        // The other service signs its calls; it has a bucket of its own, so a burst of events is not
        // counted as one visitor and does not use up anything a person needs
        if (path.startsWith("/api/v1/service/")) {
            return take(response, "service|" + ip, allowed.servicePerIp(), MINUTE, path);
        }
        if (path.startsWith("/api/auth/login")) {
            return take(response, "credentials|" + ip, allowed.credentialsPerIp(), MINUTE, path);
        }
        if (path.startsWith("/api/auth/register")) {
            // The daily limits stop accounts being farmed slowly. The order matters: one address
            // is stopped by its own limit before it can use up everyone's.
            return take(response, "credentials|" + ip, allowed.credentialsPerIp(), MINUTE, path)
                    && take(response, "registrations|" + ip, allowed.registrationsPerIpPerDay(), DAY, path)
                    && take(response, "registrations", allowed.registrationsPerDay(), DAY, path);
        }
        if (path.startsWith("/api/auth/webauthn/authenticate")) {
            return take(response, "passkeys|" + ip, allowed.passkeysPerIp(), MINUTE, path);
        }
        if (path.startsWith("/api/auth/precheck")) {
            return take(response, "precheck|" + ip, allowed.precheckPerIp(), MINUTE, path);
        }
        // Approvals carry authenticator codes. A bucket of their own, the size of the payments one
        if (post && path.startsWith("/api/approvals/")) {
            return take(response, "approvals|" + ip, allowed.paymentsPerIp(), MINUTE, path)
                    && (account == null || take(response, "approvals-account|" + account,
                    allowed.paymentsPerAccount(), MINUTE, path));
        }
        // Passwords and one-time codes from someone already signed in
        if (post && asksForSecret(path)) {
            return take(response, "otp|" + ip, allowed.otpPerIp(), MINUTE, path)
                    && (account == null || take(response, "otp-account|" + account,
                    allowed.otpPerAccount(), MINUTE, path));
        }
        if (post && movesMoney(path)) {
            boolean allowedNow = take(response, "payments|" + ip, allowed.paymentsPerIp(), MINUTE, path)
                    && (account == null || take(response, "payments-account|" + account,
                    allowed.paymentsPerAccount(), MINUTE, path));
            // The assistant costs the operator something, so it also has a ceiling for everyone together
            if (allowedNow && account != null && path.startsWith("/api/ai/")) {
                return take(response, "ai|" + account, allowed.aiPerAccountPerDay(), DAY, path)
                        && take(response, "ai", allowed.aiPerDay(), DAY, path);
            }
            return allowedNow;
        }
        // Statements read a whole history and build a file, so they are limited more tightly
        if (account != null && path.startsWith("/api/export/")
                && !take(response, "exports|" + account, allowed.exportsPerAccount(), MINUTE, path)) {
            return false;
        }
        return take(response, "requests|" + ip, allowed.requestsPerIp(), MINUTE, path)
                && (account == null
                || take(response, "requests-account|" + account, allowed.requestsPerAccount(), MINUTE, path));
    }

    private static boolean asksForSecret(String path) {
        return path.startsWith("/api/totp/") || path.startsWith("/api/auth/step-up")
                || path.startsWith("/api/auth/password");
    }

    private static boolean movesMoney(String path) {
        return path.startsWith("/api/payments/") || path.startsWith("/api/schedules") || path.startsWith("/api/ai/");
    }

    private boolean take(HttpServletResponse response, String key, int capacity, Duration period, String path)
            throws IOException {
        ConsumptionProbe probe = limits.consume(key, capacity, period);
        response.setHeader("X-RateLimit-Limit", String.valueOf(capacity));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(probe.getRemainingTokens()));
        if (probe.isConsumed()) {
            return true;
        }
        long seconds = TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1;
        log.warn("Rate limit reached: key={} path={}", key, path);
        response.setHeader("Retry-After", String.valueOf(seconds));
        Problems.write(response, objectMapper, HttpStatus.TOO_MANY_REQUESTS,
                "Too many requests. Try again in " + seconds + " seconds.");
        return false;
    }
}
