package com.global.atm_blockchain.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/** A deposit or withdrawal. Decimal places are checked against the currency. */
public record PaymentRequest(
        @NotNull @Positive
        BigDecimal amount,
        @NotNull @Pattern(regexp = "USD|ETH", message = "must be USD or ETH")
        String currency) {}
