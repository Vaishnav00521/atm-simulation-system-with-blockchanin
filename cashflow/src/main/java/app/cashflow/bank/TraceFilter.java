package app.cashflow.bank;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Puts the trace id the Demo Bank sent into this request's log lines, so that one search finds an
 * event in both services. An id that could forge a log line is not used.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "traceId";
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String trace = request.getHeader("X-Trace-Id");
        boolean usable = trace != null && SAFE.matcher(trace).matches();
        if (usable) {
            MDC.put(MDC_KEY, trace);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (usable) {
                MDC.remove(MDC_KEY);
            }
        }
    }
}
