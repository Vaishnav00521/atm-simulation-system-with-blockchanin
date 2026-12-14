package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AuthProperties;
import com.global.atm_blockchain.fraud.FraudAlerts;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.security.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.Arrays;

/**
 * Remembers which browsers a person has signed in from, by a long-lived cookie that page
 * scripts cannot read. The cookie proves nothing and lets nobody in: a browser without a
 * familiar one only raises an alert. The first browser an account is seen on is taken as its own.
 */
@Component
public class KnownDevices {

    public static final String COOKIE = "atm_device";
    private static final Duration KEPT = Duration.ofDays(365);
    private static final int LONGEST_TOKEN = 100;
    private static final int AGENT_LENGTH = 255;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final FraudAlerts alerts;
    private final AuditLogService audit;
    private final AuthProperties properties;

    public KnownDevices(DataSource dataSource, PlatformTransactionManager transactionManager, FraudAlerts alerts,
                        AuditLogService audit, AuthProperties properties) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.alerts = alerts;
        this.audit = audit;
        this.properties = properties;
    }

    /** Call on every successful sign-in. */
    public void signedIn(User user, HttpServletRequest request, HttpServletResponse response, String ip) {
        // One browser keeps one identifier, however many accounts use it
        String token = read(request);
        if (token == null) {
            token = Tokens.random();
        }
        String hash = Tokens.hash(token);
        String agent = agent(request);
        inTransaction.executeWithoutResult(status -> {
            if (jdbc.update("update known_devices set last_seen_at = now() where user_id = ? and device_hash = ?",
                    user.getId(), hash) == 1) {
                return;
            }
            boolean hasOthers = jdbc.queryForObject(
                    "select exists (select 1 from known_devices where user_id = ?)", Boolean.class, user.getId());
            int added = jdbc.update("""
                            insert into known_devices (user_id, device_hash, user_agent) values (?, ?, ?)
                            on conflict do nothing""",
                    user.getId(), hash, agent);
            if (added == 1 && hasOthers) {
                alerts.newDevice(user.getId(), agent);
                audit.logSuccess(user.getUsername(), "NEW_DEVICE", agent, ip);
            }
        });
        AuthProperties.Cookie cookie = properties.cookie();
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, token)
                .httpOnly(true)
                .secure(cookie.secure())
                .sameSite(cookie.sameSite())
                .partitioned(cookie.partitioned())
                .path("/api/auth")
                .maxAge(KEPT)
                .build()
                .toString());
    }

    @Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT10M")
    public void forgetUnused() {
        jdbc.update("delete from known_devices where last_seen_at < now() - make_interval(days => ?)",
                (int) KEPT.toDays());
    }

    private static String read(HttpServletRequest request) {
        return request.getCookies() == null ? null : Arrays.stream(request.getCookies())
                .filter(cookie -> COOKIE.equals(cookie.getName()))
                .map(cookie -> cookie.getValue())
                .filter(value -> !value.isBlank() && value.length() <= LONGEST_TOKEN)
                .findFirst()
                .orElse(null);
    }

    private static String agent(HttpServletRequest request) {
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent == null || agent.isBlank()) {
            return "unknown browser";
        }
        return agent.length() <= AGENT_LENGTH ? agent : agent.substring(0, AGENT_LENGTH);
    }
}
