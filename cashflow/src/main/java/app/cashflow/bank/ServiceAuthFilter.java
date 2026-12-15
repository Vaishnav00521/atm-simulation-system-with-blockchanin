package app.cashflow.bank;

import app.cashflow.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * The only way in to /api/v1/service/**. A request is let in by the Demo Bank's signature or not at
 * all, a person's token is never read on these paths, and every way of failing gets the same answer.
 * Not a bean: Spring Security places it in its own chain.
 */
public class ServiceAuthFilter extends OncePerRequestFilter {

    public static final String PREFIX = "/api/v1/service/";
    public static final String ROLE = "SERVICE_BANK";
    /** Events are small; anything larger is not one. */
    static final int MAX_BODY_BYTES = 64 * 1024;

    private static final Logger log = LoggerFactory.getLogger(ServiceAuthFilter.class);

    private final AppProperties.Integration properties;

    public ServiceAuthFilter(AppProperties.Integration properties) {
        this.properties = properties;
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
            problem(response, 404, "This feature is switched off.");
            return;
        }
        if (!properties.configured()) {
            problem(response, 503, "Try again later.");
            return;
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES || !signedByBank(request, body)) {
            // The reason goes to the operator's log, never to the caller, and never the signature
            log.warn("Service call refused: method={} path={}", request.getMethod(), request.getRequestURI());
            problem(response, 401, "Not authorised.");
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "service:bank", null, List.of(new SimpleGrantedAuthority("ROLE_" + ROLE))));
        chain.doFilter(new CachedBody(request, body), response);
    }

    private boolean signedByBank(HttpServletRequest request, byte[] body) {
        String signature = request.getHeader("X-Signature");
        long timestamp;
        try {
            timestamp = Long.parseLong(request.getHeader("X-Timestamp"));
        } catch (NumberFormatException missingOrMalformed) {
            return false;
        }
        if (!"bank".equals(request.getHeader("X-Service-Id"))
                || Math.abs(Instant.now().getEpochSecond() - timestamp) > ServiceSignature.MAX_SKEW_SECONDS) {
            return false;
        }
        // The current secret, then the previous one while it is being changed. Both are always tried,
        // so the time taken does not say which one a caller used.
        boolean current = ServiceSignature.matches(properties.bankToCashflowSecret(), signature, request.getMethod(),
                request.getRequestURI(), request.getQueryString(), timestamp, body);
        boolean previous = ServiceSignature.matches(properties.bankToCashflowSecretPrevious(), signature,
                request.getMethod(), request.getRequestURI(), request.getQueryString(), timestamp, body);
        return current | previous;
    }

    private static void problem(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        // The same shape as every other refusal of this API (RFC 9457), and as the file describes it
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\""
                + org.springframework.http.HttpStatus.valueOf(status).getReasonPhrase()
                + "\",\"status\":" + status + ",\"detail\":\"" + message + "\"}");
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
