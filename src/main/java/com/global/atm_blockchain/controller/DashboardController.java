package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.AccountService;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.dto.DashboardMetrics;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final UserRepository userRepository;
    private final AccountService accounts;

    public DashboardController(UserRepository userRepository, AccountService accounts) {
        this.userRepository = userRepository;
        this.accounts = accounts;
    }

    @GetMapping("/metrics")
    public DashboardMetrics getLiveMetrics(Principal principal) {
        User user = userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));

        return new DashboardMetrics(accounts.balance(user.getId(), CurrencyCode.USD),
                accounts.balance(user.getId(), CurrencyCode.ETH));
    }
}
