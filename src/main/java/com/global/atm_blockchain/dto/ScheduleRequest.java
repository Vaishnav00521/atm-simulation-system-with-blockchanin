package com.global.atm_blockchain.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** What a client may set on a new schedule. The ID, owner and next run time are the server's. */
public record ScheduleRequest(
        @NotNull @Pattern(regexp = "DEPOSIT|WITHDRAW|TRANSFER", message = "must be DEPOSIT, WITHDRAW or TRANSFER")
        String type,
        @NotNull @Pattern(regexp = "USD|ETH", message = "must be USD or ETH")
        String currency,
        @NotNull @Positive @Digits(integer = 15, fraction = 18)
        BigDecimal amount,
        @Size(max = 100)
        String targetAddress,   // recipient's username, for TRANSFER
        @NotBlank @Size(max = 100)
        String cronExpression) {}
