package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.config.properties.LedgerProperties;
import com.global.atm_blockchain.exception.VelocityLimitExceededException;
import com.global.atm_blockchain.repository.TransactionRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

/**
 * Caps on money leaving an account (withdrawals and transfers) over the last 24 hours and
 * 7 days. They limit the damage of a stolen login.
 */
@Component
public class VelocityPolicy {

    public record Usage(BigDecimal dailyUsed, BigDecimal dailyLimit,
                        BigDecimal weeklyUsed, BigDecimal weeklyLimit) {}

    private final TransactionRepository transactions;
    private final LedgerProperties limits;

    public VelocityPolicy(TransactionRepository transactions, LedgerProperties limits) {
        this.transactions = transactions;
        this.limits = limits;
    }

    public Usage usage(Long userId) {
        Instant now = Instant.now();
        return new Usage(
                spentSince(userId, now.minus(Duration.ofHours(24))), Money.format(limits.dailyLimit()),
                spentSince(userId, now.minus(Duration.ofDays(7))), Money.format(limits.weeklyLimit()));
    }

    /** Call while holding the account lock, or two requests can both pass. */
    public void check(Long userId, BigDecimal amount) {
        Usage usage = usage(userId);
        refuseIfOver("Daily", amount, usage.dailyUsed(), usage.dailyLimit(), usage);
        refuseIfOver("Weekly", amount, usage.weeklyUsed(), usage.weeklyLimit(), usage);
    }

    private BigDecimal spentSince(Long userId, Instant since) {
        return Money.format(transactions.sumOutgoing(userId, since));
    }

    private void refuseIfOver(String period, BigDecimal amount, BigDecimal used, BigDecimal limit, Usage usage) {
        if (used.add(amount).compareTo(limit) > 0) {
            throw new VelocityLimitExceededException(
                    "%s %s limit exceeded. Limit: %s, used: %s, requested: %s".formatted(
                            period, limits.currency(), limit.toPlainString(), used.toPlainString(),
                            amount.toPlainString()),
                    usage.dailyUsed(), usage.dailyLimit(), usage.weeklyUsed(), usage.weeklyLimit(),
                    limits.currency());
        }
    }
}
