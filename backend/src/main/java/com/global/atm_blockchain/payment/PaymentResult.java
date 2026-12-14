package com.global.atm_blockchain.payment;

/** @param replayed true when an earlier request with the same key already did this */
public record PaymentResult(TransactionView transaction, boolean replayed) {}
