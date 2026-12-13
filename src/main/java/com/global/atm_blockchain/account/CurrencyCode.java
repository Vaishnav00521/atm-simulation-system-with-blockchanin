package com.global.atm_blockchain.account;

import com.global.atm_blockchain.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;

/** The currencies an account can hold. */
public enum CurrencyCode {
    USD(2),
    ETH(18);

    private static final int MAX_INTEGER_DIGITS = 15;

    private final int maxDecimals;

    CurrencyCode(int maxDecimals) {
        this.maxDecimals = maxDecimals;
    }

    /** Refuses amounts that are not positive or cannot exist in this currency. */
    public void requireValidAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "amount: must be greater than 0");
        }
        BigDecimal exact = amount.stripTrailingZeros();
        if (exact.scale() > maxDecimals) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "amount: " + name() + " allows at most " + maxDecimals + " decimal places");
        }
        if (exact.precision() - exact.scale() > MAX_INTEGER_DIGITS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "amount: is too large");
        }
    }

    /** At least two decimals, without the trailing zeros the database pads with. */
    public static BigDecimal format(BigDecimal amount) {
        BigDecimal exact = amount.stripTrailingZeros();
        return exact.scale() < 2 ? exact.setScale(2) : exact;
    }
}
