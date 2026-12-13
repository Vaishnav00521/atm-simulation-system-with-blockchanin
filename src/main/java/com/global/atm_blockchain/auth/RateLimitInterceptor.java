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
        String ip = clientIpResolver.resolve(request);
        RateLimitProperties allowed = limits.properties();
        Principal principal = request.getUserPrincipal();
        String account = principal == null ? null : principal.getName().toLowerCase(Locale.ROOT);

        if (path.startsWith("/api/auth/login") || path.startsWith("/api/auth/register")) {
            return take(response, "credentials|" + ip, allowed.credentialsPerIp(), path);
        }
        if (path.startsWith("/api/auth/webauthn/authenticate")) {
            return take(response, "passkeys|" + ip, allowed.passkeysPerIp(), path);
        }
        if (path.startsWith("/api/auth/precheck")) {
            return take(response, "precheck|" + ip, allowed.precheckPerIp(), path);
        }
        if ("POST".equals(request.getMethod()) && movesMoney(path)) {
            return take(response, "payments|" + ip, allowed.paymentsPerIp(), path)
                    && (account == null
                    || take(response, "payments-account|" + account, allowed.paymentsPerAccount(), path));
        }
        return take(response, "requests|" + ip, allowed.requestsPerIp(), path)
                && (account == null
                || take(response, "requests-account|" + account, allowed.requestsPerAccount(), path));
    }

    private static boolean movesMoney(String path) {
        return path.startsWith("/api/payments/") || path.startsWith("/api/chain/") || path.startsWith("/api/wallet/")
                || path.startsWith("/api/schedules") || path.startsWith("/api/ai/");
    }

    private boolean take(HttpServletResponse response, String key, int capacity, String path) throws IOException {
        ConsumptionProbe probe = limits.consume(key, capacity, MINUTE);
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
