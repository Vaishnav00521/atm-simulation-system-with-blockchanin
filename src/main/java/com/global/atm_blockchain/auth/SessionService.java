package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AuthProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.security.AuditLogService;
import com.global.atm_blockchain.util.JwtUtil;
import org.hibernate.Hibernate;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Sessions live in the database, so that logging out still counts after a restart. A
 * short access token names its session, and a refresh token, replaced on every use, gets
 * new access tokens. A session ends when the person has been idle too long: only signing
 * in and keepAlive, which the web app sends while it is being used, push that time back.
 */
@Service
public class SessionService {

    public static final String ENDED = "Your session has ended. Please log in again.";

    /**
     * refreshToken is null when only the access token was renewed. cookieExpires is how long the
     * browser keeps the cookie, which is the longest the session can last: whether it still
     * works is decided here.
     */
    public record Issued(String accessToken, String refreshToken, LocalDateTime cookieExpires, User user) {}

    private final SessionRepository sessions;
    private final JwtUtil jwtUtil;
    private final AuditLogService audit;
    private final AuthProperties properties;
    private final TransactionTemplate inTransaction;

    public SessionService(SessionRepository sessions, JwtUtil jwtUtil, AuditLogService audit,
                          AuthProperties properties, PlatformTransactionManager transactionManager) {
        this.sessions = sessions;
        this.jwtUtil = jwtUtil;
        this.audit = audit;
        this.properties = properties;
        this.inTransaction = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public Issued open(User user, String ip, String userAgent) {
        LocalDateTime now = LocalDateTime.now();
        String id = UUID.randomUUID().toString();
        String refreshToken = id + "." + Tokens.random();
        LocalDateTime longest = now.plus(properties.sessionMaxAge());
        Session session = new Session(id, user, Tokens.hash(refreshToken), now, idleUntil(now, now), ip, userAgent);
        sessions.save(session);
        return new Issued(access(user, id), refreshToken, longest, user);
    }

    /** The person is still there: the idle time starts again. No token changes. */
    @Transactional
    public void keepAlive(String sessionId) {
        LocalDateTime now = LocalDateTime.now();
        sessions.lock(sessionId)
                .filter(session -> session.isActive(now))
                .ifPresent(session -> session.keepAlive(now, idleUntil(now, session.getCreatedAt())));
    }

    /**
     * Exchanges a refresh token for a new pair. An old token that comes back means two
     * parties hold this session, so the session ends for both.
     */
    public Issued refresh(String refreshToken, String ip) {
        String id = sessionId(refreshToken).orElseThrow(SessionService::loginAgain);
        String hash = Tokens.hash(refreshToken);

        // The outcome is returned rather than thrown so that a revocation is committed
        Issued issued = inTransaction.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            Session session = sessions.lock(id).orElse(null);
            if (session == null || !session.isActive(now)) {
                return null;
            }
            User user = (User) Hibernate.unproxy(session.getUser());
            if (Tokens.sameHash(hash, session.getTokenHash())) {
                String next = id + "." + Tokens.random();
                session.rotate(Tokens.hash(next), now, ip);
                return new Issued(access(user, id), next,
                        session.getCreatedAt().plus(properties.sessionMaxAge()), user);
            }
            if (Tokens.sameHash(hash, session.getPreviousHash())
                    && session.getRotatedAt().plus(properties.rotationGrace()).isAfter(now)) {
                // Another tab rotated a moment ago; it holds the new refresh token
                return new Issued(access(user, id), null, null, user);
            }
            session.revoke(now);
            audit.logFailure(user.getUsername(), "REFRESH_REUSE", "A replaced refresh token was used again", ip);
            return null;
        });
        if (issued == null) {
            throw loginAgain();
        }
        return issued;
    }

    /** The session an access token names, if it may still be used from this address. */
    @Transactional(readOnly = true)
    public Optional<Session> findUsable(JwtUtil.AccessClaims claims, String ip) {
        return findOpen(claims)
                // A stolen access token is no use elsewhere; the owner's browser simply refreshes
                .filter(session -> !properties.bindAccessTokenToIp() || session.getIpAddress() == null
                        || session.getIpAddress().equals(ip));
    }

    /** The session an access token names, wherever it is presented from. */
    @Transactional(readOnly = true)
    public Optional<Session> findOpen(JwtUtil.AccessClaims claims) {
        LocalDateTime now = LocalDateTime.now();
        return sessions.findWithUser(claims.sessionId())
                .filter(session -> session.isActive(now))
                .filter(session -> session.getUser().getUsername().equals(claims.username()));
    }

    /** Ends the session a refresh token belongs to. Only its current or last token may do so. */
    @Transactional
    public Optional<String> revokeByRefreshToken(String refreshToken) {
        String hash = Tokens.hash(refreshToken);
        return sessionId(refreshToken).flatMap(sessions::lock)
                .filter(session -> Tokens.sameHash(hash, session.getTokenHash())
                        || Tokens.sameHash(hash, session.getPreviousHash()))
                .map(session -> {
                    session.revoke(LocalDateTime.now());
                    return session.getUser().getUsername();
                });
    }

    @Transactional
    public Optional<String> revoke(String sessionId) {
        return sessions.lock(sessionId).map(session -> {
            session.revoke(LocalDateTime.now());
            return session.getUser().getUsername();
        });
    }

    @Transactional
    public int revokeAll(Long userId) {
        return sessions.revokeAll(userId, LocalDateTime.now());
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    @Transactional
    public void deleteEnded() {
        sessions.deleteEndedBefore(LocalDateTime.now().minusDays(1));
    }

    private String access(User user, String sessionId) {
        return jwtUtil.generateToken(user.getUsername(), sessionId, properties.accessTokenTtl());
    }

    private static Optional<String> sessionId(String refreshToken) {
        int dot = refreshToken == null ? -1 : refreshToken.indexOf('.');
        return dot == 36 ? Optional.of(refreshToken.substring(0, dot)) : Optional.empty();
    }

    /* Idle time from now, but never past the longest a session may last. */
    private LocalDateTime idleUntil(LocalDateTime now, LocalDateTime created) {
        LocalDateTime idle = now.plus(properties.refreshTokenTtl());
        LocalDateTime longest = created.plus(properties.sessionMaxAge());
        return idle.isBefore(longest) ? idle : longest;
    }

    private static ApiException loginAgain() {
        return new ApiException(HttpStatus.UNAUTHORIZED, ENDED);
    }
}
