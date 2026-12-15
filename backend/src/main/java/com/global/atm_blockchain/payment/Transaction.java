package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.User;
import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One movement of money, written once. Its two sides are in the ledger. A missing payer or
 * payee is the bank: cash paid in or out, or the opening balance.
 */
@Entity
@Immutable
@Table(name = "transactions")
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reference_id", nullable = false, length = 64)
    private String referenceId;

    @Column(nullable = false, length = 16)
    private String type;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 16)
    private String status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payer_id")
    private User payer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payee_id")
    private User payee;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Transaction() {}

    public Transaction(String referenceId, String type, String currency, BigDecimal amount,
                       User payer, User payee, Instant createdAt) {
        this.referenceId = referenceId;
        this.type = type;
        this.currency = currency;
        this.amount = amount;
        this.status = "SUCCESS";
        this.payer = payer;
        this.payee = payee;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getReferenceId() { return referenceId; }
    public String getType() { return type; }
    public String getCurrency() { return currency; }
    public BigDecimal getAmount() { return amount; }
    public String getStatus() { return status; }
    public User getPayer() { return payer; }
    public User getPayee() { return payee; }
    public Long getPayerId() { return payer == null ? null : payer.getId(); }
    public Long getPayeeId() { return payee == null ? null : payee.getId(); }
    public Instant getCreatedAt() { return createdAt; }
}
