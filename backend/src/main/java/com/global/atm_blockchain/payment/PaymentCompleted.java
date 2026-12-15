package com.global.atm_blockchain.payment;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Published inside the payment's own database transaction, once the money has moved, so that
 * something that must happen with the payment (queueing it for a linked app) commits or rolls back
 * with it. It carries what a listener may need and no more; a missing payer or payee is the bank.
 */
public record PaymentCompleted(long transactionId, PaymentType type, BigDecimal amount, String currency,
                               Instant occurredAt,
                               Long payerId, String payerUsername, BigDecimal payerBalanceAfter,
                               Long payeeId, String payeeUsername, BigDecimal payeeBalanceAfter) {}
