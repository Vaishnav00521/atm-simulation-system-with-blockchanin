package com.global.atm_blockchain.auth;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A single-use stand-in for the authenticator app. Only its hash is kept. */
@Entity
@Table(name = "totp_recovery_codes")
public class RecoveryCode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false, length = 64)
    private String codeHash;

    private LocalDateTime usedAt;

    protected RecoveryCode() {}

    RecoveryCode(Long userId, String codeHash) {
        this.userId = userId;
        this.codeHash = codeHash;
    }
}
