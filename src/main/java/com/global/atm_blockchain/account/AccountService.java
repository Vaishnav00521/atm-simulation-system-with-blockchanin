package com.global.atm_blockchain.account;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/** Read access to balances. Changes go through PaymentService. */
@Service
public class AccountService {

    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public BigDecimal balance(Long userId, CurrencyCode currency) {
        return CurrencyCode.format(accounts.findByUserIdAndCurrency(userId, currency)
                .map(Account::getBalance)
                .orElse(BigDecimal.ZERO));
    }
}
