package com.global.atm_blockchain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record TransferRequest(
        @NotNull @Positive
        BigDecimal amount,
        @NotNull @Pattern(regexp = "USD|ETH", message = "must be USD or ETH")
        String currency,
        @NotBlank @Size(max = 100)
        String recipient) {}
