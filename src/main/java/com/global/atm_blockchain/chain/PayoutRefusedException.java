package com.global.atm_blockchain.chain;

/** The contract rejects the payment; sending it would only waste gas. */
public class PayoutRefusedException extends RuntimeException {

    public PayoutRefusedException(String message) {
        super(message);
    }
}
