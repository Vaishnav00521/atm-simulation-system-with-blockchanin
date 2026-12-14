package com.global.atm_blockchain.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.common.Problems;
import com.global.atm_blockchain.config.properties.AppProperties;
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

/**
 * Where secrets are required, refuses what the host's proxy says arrived over plain HTTP.
 * Hosts redirect to HTTPS themselves; this is in case one does not. The health check at "/"
 * holds nothing and stays open.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class HttpsOnlyFilter extends OncePerRequestFilter {

    private final boolean required;
    private final ObjectMapper objectMapper;

    public HttpsOnlyFilter(AppProperties properties, ObjectMapper objectMapper) {
        this.required = properties.security().requireSecrets();
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (required && "http".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"))
                && !"/".equals(request.getRequestURI())) {
            Problems.write(response, objectMapper, HttpStatus.FORBIDDEN, "Use HTTPS.");
            return;
        }
        chain.doFilter(request, response);
    }
}
