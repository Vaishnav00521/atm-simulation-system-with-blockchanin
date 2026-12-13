package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.CurrencyCode;

import java.math.BigDecimal;

/**
 * A request to move money.
 *
 * @param recipient      username to receive a TRANSFER; ignored otherwise
 * @param idempotencyKey a repeat of the same key for the same user moves nothing
 */
public record PaymentCommand(
        String username,
        PaymentType type,
        CurrencyCode currency,
        BigDecimal amount,
        String recipient,
        String idempotencyKey,
        String clientIp) {}
