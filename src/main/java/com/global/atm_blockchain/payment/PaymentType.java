package com.global.atm_blockchain.payment;

public enum PaymentType {
    DEPOSIT,
    WITHDRAW,
    TRANSFER,
    /** Ether sent to the user's own wallet; see PaymentService.withdrawOnchain. */
    CHAIN_WITHDRAW,
    /** Gives back a CHAIN_WITHDRAW that the chain did not carry out. */
    REVERSAL,
    /** A starting balance; created with the account, never requested. */
    OPENING
}
