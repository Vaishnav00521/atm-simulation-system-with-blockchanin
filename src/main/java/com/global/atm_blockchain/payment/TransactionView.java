package com.global.atm_blockchain.payment;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.model.Transaction;
import com.global.atm_blockchain.model.User;

import java.math.BigDecimal;
import java.time.Instant;

/** A transaction as one of its two sides sees it. */
public record TransactionView(
        Long id,
        String reference,
        String type,
        String direction,
        String currency,
        BigDecimal amount,
        String status,
        String counterparty,
        Instant timestamp,
        BigDecimal balanceAfter) {

    /** @param balanceAfter the viewer's balance right after it, or null if not looked up */
    public static TransactionView of(Transaction tx, Long viewerId, BigDecimal balanceAfter) {
        boolean out = viewerId.equals(tx.getPayerId());
        User other = out ? tx.getPayee() : tx.getPayer();
        return new TransactionView(tx.getId(), tx.getReferenceId(), tx.getType(),
                (out ? Direction.OUT : Direction.IN).name(), tx.getCurrency(), Money.format(tx.getAmount()),
                tx.getStatus(), other == null ? null : other.getUsername(), tx.getCreatedAt(),
                balanceAfter == null ? null : Money.format(balanceAfter));
    }
}
