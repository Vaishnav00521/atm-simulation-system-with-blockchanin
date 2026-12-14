package com.global.atm_blockchain.payment;

/**
 * Published when a user's money changes. It is delivered only once the change has
 * committed, and says what happened but not how much: clients fetch that themselves.
 */
public record LedgerChanged(String username, String type, String status) {}
