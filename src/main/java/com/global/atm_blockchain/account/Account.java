package com.global.atm_blockchain.account;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** One balance per user and currency. Only PaymentService changes it, under a row lock. */
@Entity
@Table(name = "accounts", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "currency"}))
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(nullable = false, precision = 38, scale = 18)
    private BigDecimal balance = BigDecimal.ZERO;

    @Version
    @Column(nullable = false)
    private Long version;

    protected Account() {}

    public Account(Long userId, CurrencyCode currency) {
        this.userId = userId;
        this.currency = currency;
    }

    /** Adds a signed amount. The caller checks funds first; this is the last line of defence. */
    public void apply(BigDecimal signedAmount) {
        BigDecimal next = balance.add(signedAmount);
        if (next.signum() < 0) {
            throw new IllegalStateException("Account " + id + " would go negative");
        }
        balance = next;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getBalance() { return balance; }
}
