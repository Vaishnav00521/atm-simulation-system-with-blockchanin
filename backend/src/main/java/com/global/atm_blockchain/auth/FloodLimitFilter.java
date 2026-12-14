package com.global.atm_blockchain.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.common.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The first thing every request meets. It keeps a ceiling per address on everything (the finer
 * limits only see requests that reach a controller, not refused sign-ins or the live-updates
 * handshake), and it tells AttackGuard about failed sign-ins, ignored limits and scanners,
 * and turns away the sign-ins of addresses the guard has blocked.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class FloodLimitFilter extends OncePerRequestFilter {

    private static final List<String> SIGN_IN = List.of("/api/auth/login", "/api/auth/register",
            "/api/auth/precheck", "/api/auth/webauthn/authenticate/");
    /* Files and pages this application has never had. Only something hunting for them asks. */
    private static final Pattern PROBE = Pattern.compile(
            "/\\.(env|git|aws|ssh)\\b|/wp-(admin|login|content|includes)|\\.php(/|$)|/phpmyadmin|/actuator|/cgi-bin",
            Pattern.CASE_INSENSITIVE);
    private static final int PROBE_WEIGHT = 5;

    private final RateLimits limits;
    private final AttackGuard guard;
    private final UrlPathHelper paths = new UrlPathHelper();
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public FloodLimitFilter(RateLimits limits, AttackGuard guard, ClientIpResolver clientIpResolver,
                            ObjectMapper objectMapper) {
        this.limits = limits;
        this.guard = guard;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String address = RateLimits.addressKey(clientIpResolver.resolve(request));
        String path = paths.getPathWithinApplication(request);
        boolean signIn = "POST".equals(request.getMethod()) && SIGN_IN.stream().anyMatch(path::startsWith);

        Duration blocked = signIn ? guard.blockedFor(address) : Duration.ZERO;
        if (!blocked.isZero()) {
            response.setHeader("Retry-After", String.valueOf(blocked.toSeconds() + 1));
            Problems.write(response, objectMapper, HttpStatus.TOO_MANY_REQUESTS,
                    "Too many suspicious requests from your network. Try again later.");
            return;
        }
        if (PROBE.matcher(path).find()) {
            guard.strike(address, PROBE_WEIGHT, "asked for files only a scanner looks for");
            Problems.write(response, objectMapper, HttpStatus.NOT_FOUND, "Not found");
            return;
        }
        if (!limits.consume("all|" + address, limits.properties().allRequestsPerIp(), Duration.ofMinutes(1))
                .isConsumed()) {
            guard.strike(address, 1, "too many requests");
            response.setHeader("Retry-After", "60");
            Problems.write(response, objectMapper, HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Try again soon.");
            return;
        }

        chain.doFilter(request, response);

        if (signIn && response.getStatus() == HttpStatus.UNAUTHORIZED.value()) {
            guard.strike(address, 1, "repeated failed sign-ins");
        } else if (response.getStatus() == HttpStatus.TOO_MANY_REQUESTS.value()
                // Someone signed in who clicks too fast is not an attack
                && (signIn || request.getHeader("Authorization") == null)) {
            guard.strike(address, 1, "carried on past a rate limit");
        }
    }
}
