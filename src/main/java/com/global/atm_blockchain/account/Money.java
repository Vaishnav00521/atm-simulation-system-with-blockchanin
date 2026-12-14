package com.global.atm_blockchain.account;

import com.global.atm_blockchain.config.properties.LedgerProperties;
import com.global.atm_blockchain.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** The rules for amounts: one currency, two decimals, never a floating-point number. */
@Component
public class Money {

    private static final int MAX_INTEGER_DIGITS = 15;

    private final String currency;

    public Money(LedgerProperties properties) {
        this.currency = properties.currency();
    }

    public String currency() {
        return currency;
    }

    /** A request may name the currency or leave it out; it cannot choose another one. */
    public void requireCurrency(String given) {
        if (given != null && !currency.equals(given)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "currency: only " + currency + " is supported");
        }
    }

    /** The amount with two decimals, or a refusal if it is not positive or cannot exist. */
    public BigDecimal requireValidAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "amount: must be greater than 0");
        }
        BigDecimal exact = amount.stripTrailingZeros();
        if (exact.scale() > 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "amount: " + currency + " allows at most 2 decimal places");
        }
        if (exact.precision() - exact.scale() > MAX_INTEGER_DIGITS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "amount: is too large");
        }
        return format(exact);
    }

    /** Two decimals. Fails rather than rounds: nothing stored has more. */
    public static BigDecimal format(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }
}
