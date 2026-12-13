package com.global.atm_blockchain.model;

import jakarta.persistence.*;
import com.global.atm_blockchain.security.AuthenticatedEncryptionEngine;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String username;

    @Column(nullable = false)
    private String password;

    private String role = "USER";

    
    @Convert(converter = AuthenticatedEncryptionEngine.class)
    @Column(length = 500) // Encrypted payload is longer than 255 chars
    private String accountNumber;

    // 🛡️ THE FIX: Adding the missing database column
    @Column(name = "kyc_verified")
    private Boolean kycVerified = false;

    // --- New Web3 Institutional Dashboard Fields ---
    
    @Convert(converter = AuthenticatedEncryptionEngine.class)
    @Column(length = 500)
    private String walletAddress;

    // --- Security Enhancement Fields ---

    // Anti-phishing: user's secret word shown on every login
    @Column(name = "anti_phishing_phrase")
    private String antiPhishingPhrase;

    // TOTP / Google Authenticator
    @Convert(converter = AuthenticatedEncryptionEngine.class)
    @Column(name = "totp_secret", length = 500)
    private String totpSecret;

    @Column(name = "totp_enabled")
    private Boolean totpEnabled = false;

    // The last accepted authenticator time step; only UserRepository.useTotpStep writes it
    @Column(name = "totp_last_step", updatable = false)
    private Long totpLastStep;

    // The random identifier this user's passkeys are bound to
    @Column(name = "webauthn_user_handle", length = 64)
    private byte[] webauthnUserHandle;

    // ==========================================
    // EXPLICIT GETTERS AND SETTERS
    // ==========================================

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }


    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }

    public Boolean getKycVerified() { return kycVerified; }
    public void setKycVerified(Boolean kycVerified) { this.kycVerified = kycVerified; }


    public String getWalletAddress() { return walletAddress; }
    public void setWalletAddress(String walletAddress) { this.walletAddress = walletAddress; }

    public String getAntiPhishingPhrase() { return antiPhishingPhrase; }
    public void setAntiPhishingPhrase(String antiPhishingPhrase) { this.antiPhishingPhrase = antiPhishingPhrase; }

    public String getTotpSecret() { return totpSecret; }
    public void setTotpSecret(String totpSecret) { this.totpSecret = totpSecret; }

    public Boolean getTotpEnabled() { return totpEnabled; }
    public void setTotpEnabled(Boolean totpEnabled) { this.totpEnabled = totpEnabled; }

    public byte[] getWebauthnUserHandle() { return webauthnUserHandle; }
    public void setWebauthnUserHandle(byte[] webauthnUserHandle) { this.webauthnUserHandle = webauthnUserHandle; }
}
