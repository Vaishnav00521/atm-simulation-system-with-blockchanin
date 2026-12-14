package com.global.atm_blockchain.account;

import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class RegistrationService {

    private final UserRepository users;
    private final PaymentService payments;

    public RegistrationService(UserRepository users, PaymentService payments) {
        this.users = users;
        this.payments = payments;
    }

    /** Saves the user and opens their account, or does neither. */
    @Transactional
    public User register(User user, BigDecimal openingBalance) {
        User saved = users.saveAndFlush(user);
        payments.openAccount(saved, openingBalance);
        return saved;
    }
}
