package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.common.Problems;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/**
 * The only way in to /api/v1/service/**. It never looks at a person's token: a request is let in by
 * its signature or not at all, and every way of failing gets the same answer, so that nothing
 * tells a caller which part was wrong. Not a bean: Spring Security places it in its own chain.
 */
public class ServiceAuthFilter extends OncePerRequestFilter {

    public static final String PREFIX = "/api/v1/service/";
    public static final String ROLE = "SERVICE_CASHFLOW";
    /** Events are small; anything larger is not one. */
    static final int MAX_BODY_BYTES = 64 * 1024;

    private static final Logger log = LoggerFactory.getLogger(ServiceAuthFilter.class);

    private final IntegrationProperties properties;
    private final ObjectMapper objectMapper;

    public ServiceAuthFilter(IntegrationProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Switched off, the endpoints are not there; set up wrongly, they cannot be trusted
        if (!properties.enabled()) {
            Problems.write(response, objectMapper, HttpStatus.NOT_FOUND, "This feature is switched off.");
            return;
        }
        if (!properties.configured()) {
            Problems.write(response, objectMapper, HttpStatus.SERVICE_UNAVAILABLE, "Try again later.");
            return;
        }
        byte[] body = readLimited(request);
        if (body == null || !signedByCashflow(request, body)) {
            // The reason goes to the operator's log, never to the caller, and never the signature
            log.warn("Service call refused: method={} path={}", request.getMethod(), request.getRequestURI());
            Problems.write(response, objectMapper, HttpStatus.UNAUTHORIZED, "Not authorised.");
            return;
        }
        var authentication = new UsernamePasswordAuthenticationToken("service:cashflow", null,
                List.of(new SimpleGrantedAuthority("ROLE_" + ROLE)));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        chain.doFilter(new CachedBody(request, body), response);
    }

    private boolean signedByCashflow(HttpServletRequest request, byte[] body) {
        String service = request.getHeader("X-Service-Id");
        String signature = request.getHeader("X-Signature");
        long timestamp;
        try {
            timestamp = Long.parseLong(request.getHeader("X-Timestamp"));
        } catch (NumberFormatException missingOrMalformed) {
            return false;
        }
        if (!"cashflow".equals(service) || Math.abs(Instant.now().getEpochSecond() - timestamp)
                > ServiceSignature.MAX_SKEW_SECONDS) {
            return false;
        }
        // The current secret, then the previous one while it is being changed. Both are always tried,
        // so the time taken does not say which one a caller used.
        boolean current = ServiceSignature.matches(properties.cashflowToBankSecret(), signature,
                request.getMethod(), request.getRequestURI(), request.getQueryString(), timestamp, body);
        boolean previous = ServiceSignature.matches(properties.cashflowToBankSecretPrevious(), signature,
                request.getMethod(), request.getRequestURI(), request.getQueryString(), timestamp, body);
        return current | previous;
    }

    /** Null when the body is larger than an event can be. */
    private static byte[] readLimited(HttpServletRequest request) throws IOException {
        var in = request.getInputStream();
        byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
        return bytes.length > MAX_BODY_BYTES ? null : bytes;
    }

    /** Lets the controller read the body that the filter has already read. */
    private static final class CachedBody extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBody(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream source = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public boolean isFinished() { return source.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) {}
                @Override public int read() { return source.read(); }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
