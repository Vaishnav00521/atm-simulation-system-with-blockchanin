package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.account.User;
import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One signed-in browser. Only hashes of its refresh tokens are kept. */
@Entity
@Table(name = "refresh_tokens")
public class Session {

    @Id
    @Column(length = 36)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "previous_hash", length = 64)
    private String previousHash;

    private LocalDateTime rotatedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime lastUsedAt;

    @Column(nullable = false)
    private LocalDateTime expiresAt;

    private LocalDateTime revokedAt;

    @Column(length = 64)
    private String ipAddress;

    @Column(length = 255)
    private String userAgent;

    protected Session() {}

    Session(String id, User user, String tokenHash, LocalDateTime now, LocalDateTime expiresAt,
            String ipAddress, String userAgent) {
        this.id = id;
        this.user = user;
        this.tokenHash = tokenHash;
        this.createdAt = now;
        this.lastUsedAt = now;
        this.expiresAt = expiresAt;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent == null || userAgent.length() <= 255 ? userAgent : userAgent.substring(0, 255);
    }

    boolean isActive(LocalDateTime now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    /* Replacing the token does not extend the session: it happens on a timer, not by a person. */
    void rotate(String newHash, LocalDateTime now, String ip) {
        previousHash = tokenHash;
        tokenHash = newHash;
        rotatedAt = now;
        lastUsedAt = now;
        ipAddress = ip;
    }

    void keepAlive(LocalDateTime now, LocalDateTime newExpiry) {
        lastUsedAt = now;
        expiresAt = newExpiry;
    }

    void revoke(LocalDateTime now) {
        if (revokedAt == null) {
            revokedAt = now;
        }
    }

    public String getId() { return id; }
    public User getUser() { return user; }
    String getTokenHash() { return tokenHash; }
    String getPreviousHash() { return previousHash; }
    LocalDateTime getRotatedAt() { return rotatedAt; }
    LocalDateTime getCreatedAt() { return createdAt; }
    public String getIpAddress() { return ipAddress; }
}
