package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.VelocityPolicy;
import com.global.atm_blockchain.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.security.Principal;

/** How much of the signed-in user's withdrawal limits is used. */
@RestController
@RequestMapping("/api/limits")
public class LimitsController {

    public record Limits(String currency, BigDecimal dailyUsed, BigDecimal dailyLimit,
                         BigDecimal weeklyUsed, BigDecimal weeklyLimit) {}

    private final VelocityPolicy velocity;
    private final UserRepository users;
    private final Money money;

    public LimitsController(VelocityPolicy velocity, UserRepository users, Money money) {
        this.velocity = velocity;
        this.users = users;
        this.money = money;
    }

    @GetMapping
    public Limits limits(Principal principal) {
        User user = users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        VelocityPolicy.Usage usage = velocity.usage(user.getId());
        return new Limits(money.currency(), usage.dailyUsed(), usage.dailyLimit(),
                usage.weeklyUsed(), usage.weeklyLimit());
    }
}
