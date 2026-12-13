package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.service.PriceFeedService;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.payment.VelocityPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/prices")
public class PriceFeedController {

    private final PriceFeedService priceFeedService;
    private final VelocityPolicy velocityPolicy;
    private final UserRepository userRepository;

    public PriceFeedController(PriceFeedService priceFeedService, VelocityPolicy velocityPolicy,
                               UserRepository userRepository) {
        this.priceFeedService = priceFeedService;
        this.velocityPolicy = velocityPolicy;
        this.userRepository = userRepository;
    }

    /** Current ETH prices in USD, EUR and INR. Public, no login needed. */
    @GetMapping("/eth")
    public Map<String, Object> getEthPrices() {
        return priceFeedService.asResponse();
    }

    /** The logged-in user's current withdrawal limit usage. */
    @GetMapping("/velocity")
    public Map<String, Object> getVelocityStatus(Principal principal) {
        User user = userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        Map<String, Object> response = new HashMap<>();
        addUsage(response, "fiat", velocityPolicy.usage(user.getId(), CurrencyCode.USD));
        addUsage(response, "crypto", velocityPolicy.usage(user.getId(), CurrencyCode.ETH));
        return response;
    }

    private static void addUsage(Map<String, Object> response, String prefix, VelocityPolicy.Usage usage) {
        response.put(prefix + "DailyUsed", usage.dailyUsed());
        response.put(prefix + "DailyLimit", usage.dailyLimit());
        response.put(prefix + "WeeklyUsed", usage.weeklyUsed());
        response.put(prefix + "WeeklyLimit", usage.weeklyLimit());
    }
}
