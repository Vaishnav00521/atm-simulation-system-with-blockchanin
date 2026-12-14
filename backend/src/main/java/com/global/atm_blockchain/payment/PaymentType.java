package com.global.atm_blockchain.payment;

public enum PaymentType {
    /** The balance a new account starts with; only registration makes one. */
    OPENING,
    DEPOSIT,
    WITHDRAW,
    TRANSFER
}
