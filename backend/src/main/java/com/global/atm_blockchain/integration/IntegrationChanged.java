package com.global.atm_blockchain.integration;

/** Something about a person's link changed. Says what kind of change, never an amount. */
public record IntegrationChanged(String username, String status) {}
