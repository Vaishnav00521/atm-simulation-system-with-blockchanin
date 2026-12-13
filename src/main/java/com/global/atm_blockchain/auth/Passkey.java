package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.model.User;
import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A registered WebAuthn credential. A user may have several. */
@Entity
@Table(name = "webauthn_credentials")
public class Passkey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private User user;

    @Column(nullable = false, updatable = false, length = 1023)
    private byte[] credentialId;

    @Column(nullable = false, updatable = false, length = 2048)
    private byte[] publicKey;

    @Column(nullable = false)
    private long signCount;

    @Column(nullable = false, length = 100)
    private String label;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime lastUsedAt;

    protected Passkey() {}

    public Passkey(User user, byte[] credentialId, byte[] publicKey, long signCount, String label) {
        this.user = user;
        this.credentialId = credentialId;
        this.publicKey = publicKey;
        this.signCount = signCount;
        this.label = label;
        this.createdAt = LocalDateTime.now();
    }

    void used(long newSignCount) {
        signCount = newSignCount;
        lastUsedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public byte[] getCredentialId() { return credentialId; }
    public byte[] getPublicKey() { return publicKey; }
    public long getSignCount() { return signCount; }
    public String getLabel() { return label; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getLastUsedAt() { return lastUsedAt; }
}
