package com.global.atm_blockchain.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record TransferRequest(
        @NotNull @Positive
        BigDecimal amount,
        String currency,
        @NotBlank @Size(max = 100)
        String recipient) {}
