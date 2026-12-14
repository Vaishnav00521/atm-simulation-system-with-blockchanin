package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;

/**
 * Settings under <code>app.ledger</code>.
 *
 * @param currency       the one currency every account holds (ISO 4217)
 * @param openingBalance play money a new account starts with when demo balances are on
 * @param dailyLimit     most that may leave an account in any 24 hours
 * @param weeklyLimit    most that may leave an account in any 7 days
 * @param checkpointFile where the latest hash is kept outside the database
 * @param verifyInterval how often the chain is checked and the hash written there
 */
@ConfigurationProperties("app.ledger")
public record LedgerProperties(
        @DefaultValue("INR") String currency,
        @DefaultValue("100000.00") BigDecimal openingBalance,
        @DefaultValue("50000.00") BigDecimal dailyLimit,
        @DefaultValue("200000.00") BigDecimal weeklyLimit,
        @DefaultValue("data/ledger-checkpoints.log") String checkpointFile,
        @DefaultValue("PT15M") Duration verifyInterval) {

    public LedgerProperties {
        // Money is kept with two decimals, which rules out currencies that need more
        int decimals = Currency.getInstance(currency).getDefaultFractionDigits();
        if (decimals > 2) {
            throw new IllegalStateException("APP_CURRENCY " + currency + " needs more than two decimals");
        }
        if (openingBalance.signum() < 0 || dailyLimit.signum() <= 0 || weeklyLimit.compareTo(dailyLimit) < 0) {
            throw new IllegalStateException("The opening balance cannot be negative, the daily limit must be "
                    + "above zero and the weekly limit at least as large");
        }
    }
}
