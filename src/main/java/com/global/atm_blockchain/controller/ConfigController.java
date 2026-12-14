package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.ChainProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/** What the frontend needs to know about this deployment. Public: nothing here is secret. */
@RestController
@RequestMapping("/api/config")
public class ConfigController {

    public record Chain(boolean enabled, long chainId, String networkName, String explorerUrl,
                        String contractAddress, BigDecimal maxWithdrawal) {}

    public record Config(Chain chain, boolean demoBalances, boolean demoDeposits) {}

    private final Config config;

    public ConfigController(ChainProperties chain, AppProperties properties) {
        this.config = new Config(new Chain(chain.enabled(), chain.chainId(), chain.networkName(),
                chain.explorerUrl(), chain.contractAddress(), chain.maxWithdrawal()),
                properties.features().demoBalances(), properties.features().demoDeposits());
    }

    @GetMapping
    public Config config() {
        return config;
    }
}
