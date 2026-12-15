package com.global.atm_blockchain.common;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.ControlsProperties;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the frontend needs to know about this deployment. Public: nothing here is secret. */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    /**
     * The features that can be switched off, so that the web app shows only what works.
     * {@code integration} is the link to the Cashflow Platform: off unless set up and switched on.
     */
    public record Controls(boolean freeze, boolean ownLimits, boolean notices, boolean insights, boolean integration) {}

    public record Config(String currency, boolean demoBalances, boolean demoDeposits, Controls controls) {}

    private final Config config;

    public ConfigController(Money money, AppProperties properties, ControlsProperties controls,
                            IntegrationProperties integration) {
        this.config = new Config(money.currency(),
                properties.features().demoBalances(), properties.features().demoDeposits(),
                new Controls(controls.freeze(), controls.ownLimits(), controls.notices(), controls.insights(),
                        integration.enabled()));
    }

    @GetMapping
    public Config config() {
        return config;
    }
}
