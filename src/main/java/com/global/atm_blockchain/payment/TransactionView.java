package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.Transaction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A transaction as its owner sees it. */
public record TransactionView(
        Long id,
        String reference,
        String type,
        String direction,
        String currency,
        BigDecimal amount,
        String status,
        String counterparty,
        String txHash,
        LocalDateTime timestamp,
        BigDecimal balanceAfter) {

    /** @param balanceAfter the account balance right after it, or null if not looked up */
    public static TransactionView of(Transaction tx, BigDecimal balanceAfter) {
        return new TransactionView(tx.getId(), tx.getReferenceId(), tx.getType(), tx.getDirection(),
                tx.getCurrency(), CurrencyCode.format(tx.getAmount()), tx.getStatus(), tx.getCounterparty(),
                tx.getTxHash(), tx.getTimestamp(),
                balanceAfter == null ? null : CurrencyCode.format(balanceAfter));
    }
}
