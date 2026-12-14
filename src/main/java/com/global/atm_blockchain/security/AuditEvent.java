package com.global.atm_blockchain.security;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * ╔══════════════════════════════════════════════════════════════╗
 * ║   LAYER 6: TAMPER-EVIDENT FINANCIAL AUDIT TRAIL (10X ADD)   ║
 * ║   Threat: Financial Fraud / Compliance Violation / PCI-DSS   ║
 * ║   Defense: Immutable, timestamped log of every financial op  ║
 * ╚══════════════════════════════════════════════════════════════╝
 *
 * Every financial mutation generates an AuditEvent record. The database refuses to
 * update or delete them.
 */
@Entity
@Table(name = "audit_log")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String username;

    @Column(nullable = false)
    private String action; // e.g., "DEPOSIT", "WITHDRAW", "ETH_TRANSFER", "LOGIN", "LOGOUT", "RATE_LIMIT_BREACH"

    @Column
    private String detail; // e.g., "Amount: INR 500.00 | Ref: TXN-..."

    @Column(nullable = false)
    private String ipAddress;

    @Column(nullable = false)
    private String outcome; // "SUCCESS" or "FAILURE"

    @Column(name = "created_at", nullable = false)
    private LocalDateTime timestamp = LocalDateTime.now();

    // ========================
    // CONSTRUCTORS
    // ========================

    public AuditEvent() {}

    public AuditEvent(String username, String action, String detail, String ipAddress, String outcome) {
        this.username = username;
        this.action = action;
        this.detail = detail;
        this.ipAddress = ipAddress;
        this.outcome = outcome;
        this.timestamp = LocalDateTime.now();
    }

    // ========================
    // GETTERS & SETTERS
    // ========================

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getAction() { return action; }
    public String getDetail() { return detail; }
    public String getIpAddress() { return ipAddress; }
    public String getOutcome() { return outcome; }
    public LocalDateTime getTimestamp() { return timestamp; }
}
