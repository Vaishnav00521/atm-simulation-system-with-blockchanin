package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.config.properties.AppProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the frontend needs to know about this deployment. Public: nothing here is secret. */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    public record Config(String currency, boolean demoBalances, boolean demoDeposits) {}

    private final Config config;

    public ConfigController(Money money, AppProperties properties) {
        this.config = new Config(money.currency(),
                properties.features().demoBalances(), properties.features().demoDeposits());
    }

    @GetMapping
    public Config config() {
        return config;
    }
}
