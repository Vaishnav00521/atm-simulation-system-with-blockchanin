package com.global.atm_blockchain.chain;

import java.math.BigInteger;
import java.util.Optional;

/**
 * The network, as the outbox needs it. Calls throw {@link ChainUnavailableException}
 * when the outcome is unknown, which always means: try again later.
 */
public interface ChainGateway {

    /** A call of the contract's payOut. */
    record Payout(String reference, String to, BigInteger wei) {}

    /** EIP-1559 fees, in wei per unit of gas. */
    record Fees(long maxPriorityFeePerGas, long maxFeePerGas) {}

    record SignedTransaction(String hash, String raw) {}

    record Receipt(String hash, boolean succeeded, long blockNumber) {}

    enum Broadcast {
        /** The node has it, now or already. */
        ACCEPTED,
        /** Something with this nonce has been mined, possibly this very transaction. */
        NONCE_USED
    }

    long chainId();

    /** The next nonce, counting transactions the node has not mined yet. */
    long pendingNonce();

    /** The next nonce, counting mined transactions only. */
    long minedNonce();

    Fees currentFees();

    /** @throws PayoutRefusedException if the contract would reject the payment */
    long estimateGas(Payout payout);

    /** Signs for the configured chain (EIP-155). Nothing is sent. */
    SignedTransaction sign(Payout payout, long nonce, long gasLimit, Fees fees);

    Broadcast broadcast(String rawTransaction);

    Optional<Receipt> receipt(String hash);

    long latestBlock();

    /** Whether the contract has paid this reference. */
    boolean isPaid(String reference);
}
