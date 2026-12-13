package com.global.atm_blockchain.account;

import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

@Service
public class RegistrationService {

    private final UserRepository users;
    private final PaymentService payments;

    public RegistrationService(UserRepository users, PaymentService payments) {
        this.users = users;
        this.payments = payments;
    }

    /** Saves the user and opens their accounts, or does neither. */
    @Transactional
    public User register(User user, Map<CurrencyCode, BigDecimal> openingBalances) {
        User saved = users.saveAndFlush(user);
        payments.openAccounts(saved, openingBalances);
        return saved;
    }
}
