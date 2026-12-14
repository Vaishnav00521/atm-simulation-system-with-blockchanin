package com.global.atm_blockchain.payment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/** A deposit or withdrawal. The currency may be left out; there is only one. */
public record PaymentRequest(
        @NotNull @Positive
        BigDecimal amount,
        String currency) {}
