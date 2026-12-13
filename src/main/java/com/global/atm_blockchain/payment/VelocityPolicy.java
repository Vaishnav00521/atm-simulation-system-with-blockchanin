package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.exception.VelocityLimitExceededException;
import com.global.atm_blockchain.repository.TransactionRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Caps on money leaving an account (withdrawals and transfers) over the last 24 hours
 * and 7 days, counted separately per currency. They limit the damage of a stolen login.
 */
@Component
public class VelocityPolicy {

    private record Limit(BigDecimal daily, BigDecimal weekly) {}

    private static final Map<CurrencyCode, Limit> LIMITS = Map.of(
            CurrencyCode.USD, new Limit(new BigDecimal("5000.00"), new BigDecimal("20000.00")),
            CurrencyCode.ETH, new Limit(new BigDecimal("1.50"), new BigDecimal("5.00")));

    public record Usage(BigDecimal dailyUsed, BigDecimal dailyLimit,
                        BigDecimal weeklyUsed, BigDecimal weeklyLimit) {}

    private final TransactionRepository transactions;

    public VelocityPolicy(TransactionRepository transactions) {
        this.transactions = transactions;
    }

    public Usage usage(Long userId, CurrencyCode currency) {
        LocalDateTime now = LocalDateTime.now();
        Limit limit = LIMITS.get(currency);
        return new Usage(
                spentSince(userId, currency, now.minusHours(24)), limit.daily(),
                spentSince(userId, currency, now.minusDays(7)), limit.weekly());
    }

    /** Call while holding the account lock, or two requests can both pass. */
    public void check(Long userId, CurrencyCode currency, BigDecimal amount) {
        Usage usage = usage(userId, currency);
        refuseIfOver("Daily", currency, amount, usage.dailyUsed(), usage.dailyLimit(), usage);
        refuseIfOver("Weekly", currency, amount, usage.weeklyUsed(), usage.weeklyLimit(), usage);
    }

    private BigDecimal spentSince(Long userId, CurrencyCode currency, LocalDateTime since) {
        return CurrencyCode.format(transactions.sumOutgoing(userId, currency.name(), since));
    }

    private static void refuseIfOver(String period, CurrencyCode currency, BigDecimal amount,
                                     BigDecimal used, BigDecimal limit, Usage usage) {
        if (used.add(amount).compareTo(limit) > 0) {
            throw new VelocityLimitExceededException(
                    "%s %s limit exceeded. Limit: %s, used: %s, requested: %s".formatted(
                            period, currency, limit.toPlainString(), used.toPlainString(),
                            CurrencyCode.format(amount).toPlainString()),
                    usage.dailyUsed(), usage.dailyLimit(), usage.weeklyUsed(), usage.weeklyLimit(),
                    currency.name());
        }
    }
}
