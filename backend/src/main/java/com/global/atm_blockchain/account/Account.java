package com.global.atm_blockchain.account;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

/**
 * A customer's account or one of the bank's own. Read-only here: balances are changed by
 * PaymentService, under a row lock. The bank's accounts have no running balance.
 */
@Entity
@Immutable
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(length = 32)
    private String code;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(precision = 19, scale = 2)
    private BigDecimal balance;

    protected Account() {}

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getCode() { return code; }
    public String getCurrency() { return currency; }
    public BigDecimal getBalance() { return balance; }
}
