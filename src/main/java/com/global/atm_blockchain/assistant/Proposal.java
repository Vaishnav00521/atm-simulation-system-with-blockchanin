package com.global.atm_blockchain.assistant;

import java.math.BigDecimal;

/**
 * A payment for the user to confirm. Confirming it is an ordinary call to
 * /api/payments with the user's own session: the assistant has no way to pay.
 *
 * @param action deposit, withdraw or transfer
 * @param target the recipient's username for a transfer, otherwise null
 */
public record Proposal(String action, BigDecimal amount, String currency, String target) {}
