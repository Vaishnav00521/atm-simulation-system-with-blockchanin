package com.global.atm_blockchain.dto;

import java.math.BigDecimal;

/** The signed-in user's balances. */
public record DashboardMetrics(BigDecimal fiatBalance, BigDecimal cryptoBalance) {}
