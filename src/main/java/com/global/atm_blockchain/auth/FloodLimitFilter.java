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

import java.io.IOException;
import java.time.Duration;

/**
 * A ceiling per address on everything, applied before anything else runs. The finer limits
 * only see requests that reach a controller, not refused sign-ins or the live-updates handshake.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class FloodLimitFilter extends OncePerRequestFilter {

    private final RateLimits limits;
    private final ClientIpResolver clientIpResolver;
    private final ObjectMapper objectMapper;

    public FloodLimitFilter(RateLimits limits, ClientIpResolver clientIpResolver, ObjectMapper objectMapper) {
        this.limits = limits;
        this.clientIpResolver = clientIpResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = "all|" + RateLimits.addressKey(clientIpResolver.resolve(request));
        if (limits.consume(key, limits.properties().allRequestsPerIp(), Duration.ofMinutes(1)).isConsumed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Retry-After", "60");
        Problems.write(response, objectMapper, HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Try again soon.");
    }
}
