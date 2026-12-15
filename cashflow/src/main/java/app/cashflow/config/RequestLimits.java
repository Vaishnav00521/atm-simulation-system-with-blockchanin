package app.cashflow.config;

import app.cashflow.common.Addresses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limits how often one address, and one signed-in person, may call the API. Counts are kept
 * in memory in fixed windows: they belong to one server and start again when it restarts.
 * Sign-in codes have their own limits, kept in the database.
 */
class RequestLimits extends OncePerRequestFilter {

    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration DAY = Duration.ofDays(1);
    private static final int MANY_KEYS = 50_000;
    private static final Duration SOON = Duration.ofSeconds(5);
    private static final Logger log = LoggerFactory.getLogger(RequestLimits.class);

    private record Window(long endsAt, int used) {}

    private final AppProperties.Limits limits;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final UrlPathHelper paths = new UrlPathHelper();
    private volatile long lastSweep = System.nanoTime();

    RequestLimits(AppProperties.Limits limits) {
        this.limits = limits;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (allowed(request)) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", "60");
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":429,\"detail\":\"Too many requests. Try again soon.\"}");
    }

    private boolean allowed(HttpServletRequest request) {
        // Decoded, so that an encoded letter does not move a request past its limit
        String path = paths.getPathWithinApplication(request);
        String ip = Addresses.network(request.getRemoteAddr());
        // The bank signs its calls and has a bucket of its own: a burst of events is not one visitor
        if (path.startsWith("/api/v1/service/")) {
            return take("service|" + ip, limits.servicePerIp(), MINUTE);
        }
        if (!take("ip|" + ip, limits.perIp(), MINUTE)) {
            return false;
        }
        // Payment links are secrets in the address, so guessing them is slowed further
        if (path.startsWith("/api/public/") && !take("public|" + ip, limits.publicPerIp(), MINUTE)) {
            return false;
        }
        if (path.startsWith("/api/auth/") && !take("auth|" + ip, limits.authPerIp(), MINUTE)) {
            return false;
        }
        Authentication signedIn = SecurityContextHolder.getContext().getAuthentication();
        if (signedIn == null) {
            return true;
        }
        String user = String.valueOf(signedIn.getPrincipal());
        if (!take("user|" + user, limits.perUser(), MINUTE)) {
            return false;
        }
        // Reading and writing whole spreadsheets and exports is far costlier than the rest
        if (path.endsWith("/import")) {
            return take("import|" + user, limits.importsPerUser(), MINUTE)
                    && take("import-day|" + user, limits.importsPerUserPerDay(), DAY);
        }
        if (path.endsWith("/export")) {
            return take("export|" + user, limits.exportsPerUser(), MINUTE);
        }
        if (path.endsWith("/reminders") && "POST".equals(request.getMethod())) {
            return take("reminder|" + user, limits.remindersPerUser(), MINUTE);
        }
        return true;
    }

    private boolean take(String key, int capacity, Duration period) {
        long now = System.nanoTime();
        sweep(now);
        Window window = windows.compute(key, (k, old) -> old == null || old.endsAt() - now <= 0
                ? new Window(now + period.toNanos(), 1)
                : new Window(old.endsAt(), Math.min(old.used(), capacity + 1) + 1));
        // Said once a window, so that a flood cannot fill the log as well
        if (window.used() == capacity + 1) {
            log.warn("Request limit reached: {}", key);
        }
        return window.used() <= capacity;
    }

    /**
     * Forgets finished windows, so that the map does not grow for ever: every minute, or
     * sooner when it is large. Never on every request, however large it is, because looking
     * through a large map each time would slow everyone down.
     */
    private void sweep(long now) {
        long since = now - lastSweep;
        if (since > MINUTE.toNanos() || (since > SOON.toNanos() && windows.size() > MANY_KEYS)) {
            lastSweep = now;
            windows.values().removeIf(window -> window.endsAt() - now <= 0);
        }
    }
}
