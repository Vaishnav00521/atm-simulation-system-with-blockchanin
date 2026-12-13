package com.global.atm_blockchain.chain;

import com.global.atm_blockchain.chain.ChainGateway.Fees;
import com.global.atm_blockchain.chain.ChainGateway.Payout;
import com.global.atm_blockchain.chain.ChainGateway.Receipt;
import com.global.atm_blockchain.chain.ChainGateway.SignedTransaction;
import com.global.atm_blockchain.config.properties.ChainProperties;
import com.global.atm_blockchain.payment.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.web3j.utils.Convert;

import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Carries out the payments in the outbox and watches them until they are final.
 *
 * <p>Two rules make this safe to interrupt at any point. A transaction is saved, with its
 * hash, before it is sent. And money is given back to the user only when the chain has
 * settled that the payment did not and cannot happen under its reference.
 */
@Component
@ConditionalOnProperty(name = "app.chain.enabled", havingValue = "true")
public class ChainOutbox {

    private static final Logger log = LoggerFactory.getLogger(ChainOutbox.class);
    private static final int STEPS_PER_RUN = 3;

    private final ChainTransferRepository transfers;
    private final ChainGateway chain;
    private final PaymentService payments;
    private final ChainProperties properties;
    private final TransactionTemplate inTransaction;

    public ChainOutbox(ChainTransferRepository transfers, ChainGateway chain, PaymentService payments,
                       ChainProperties properties, PlatformTransactionManager transactionManager) {
        this.transfers = transfers;
        this.chain = chain;
        this.payments = payments;
        this.properties = properties;
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.inTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Scheduled(fixedDelayString = "${app.chain.poll-interval:PT5S}")
    public void run() {
        for (Long id : transfers.findDue(LocalDateTime.now())) {
            try {
                // Each step commits before the next, so that progress survives a crash
                for (int i = 0; i < STEPS_PER_RUN && step(id); i++) {
                    log.debug("Chain transfer {} advanced", id);
                }
            } catch (ChainUnavailableException e) {
                log.warn("Chain transfer {} will be retried: {}", id, e.getMessage());
                postpone(id, e.getMessage());
            } catch (RuntimeException e) {
                log.error("Chain transfer {} failed unexpectedly", id, e);
                postpone(id, e.getClass().getSimpleName());
            }
        }
    }

    /** Moves one payment forward by one state; true if there may be more to do now. */
    private boolean step(Long id) {
        return Boolean.TRUE.equals(inTransaction.execute(status -> {
            ChainTransfer transfer = transfers.lock(id).orElse(null);
            if (transfer == null || transfer.getStatus().isFinal()) {
                return false;
            }
            requireSameNetwork(transfer);
            return switch (transfer.getStatus()) {
                case PENDING -> sign(transfer);
                case SIGNED -> send(transfer);
                case SUBMITTED -> watch(transfer);
                default -> false;
            };
        }));
    }

    /* A payment queued for one network or contract must never be sent to another. */
    private void requireSameNetwork(ChainTransfer transfer) {
        if (transfer.getChainId() != properties.chainId()
                || !transfer.getContractAddress().equalsIgnoreCase(properties.contractAddress().strip())) {
            throw new ChainUnavailableException("Queued for chain " + transfer.getChainId() + " and contract "
                    + transfer.getContractAddress() + ", which are not the configured ones");
        }
        long actual = chain.chainId();
        if (actual != properties.chainId()) {
            throw new ChainUnavailableException("The node is on chain " + actual
                    + " but app.chain.chain-id is " + properties.chainId());
        }
    }

    private boolean sign(ChainTransfer transfer) {
        Payout payout = payout(transfer);
        long gas;
        try {
            gas = chain.estimateGas(payout);
        } catch (PayoutRefusedException refused) {
            if (chain.isPaid(transfer.getReference())) {
                confirm(transfer, null, null);
            } else {
                // Nothing signed for this reference is outstanding, so it cannot be paid later
                fail(transfer, "The contract refused the payment: " + refused.getMessage());
            }
            return false;
        }
        transfers.lockNonces();
        Long highest = transfers.highestNonceInFlight();
        long nonce = Math.max(chain.pendingNonce(), highest == null ? 0 : highest + 1);
        Fees fees = chain.currentFees();
        long gasLimit = gas + gas / 5; // room for state that changed since the estimate
        transfer.signed(nonce, gasLimit, fees, chain.sign(payout, nonce, gasLimit, fees));
        return true;
    }

    private boolean send(ChainTransfer transfer) {
        if (chain.broadcast(transfer.getRawTransaction()) == ChainGateway.Broadcast.ACCEPTED) {
            transfer.submitted();
            return true;
        }
        // The nonce is taken: by us if a receipt exists, otherwise by some other transaction
        if (findReceipt(transfer).isPresent()) {
            transfer.submitted();
            return true;
        }
        startAgain(transfer);
        return false;
    }

    private boolean watch(ChainTransfer transfer) {
        Optional<Receipt> receipt = findReceipt(transfer);
        if (receipt.isPresent()) {
            settle(transfer, receipt.get());
            return false;
        }
        if (chain.minedNonce() > transfer.getNonce()) {
            // Look again: it may have been mined between the two questions
            receipt = findReceipt(transfer);
            if (receipt.isPresent()) {
                settle(transfer, receipt.get());
            } else {
                startAgain(transfer);
            }
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (transfer.getSubmittedAt().plus(properties.replaceAfter()).isBefore(now)) {
            replace(transfer);
            return true;
        }
        if (transfer.getBroadcastAt().plus(properties.rebroadcastAfter()).isBefore(now)) {
            chain.broadcast(transfer.getRawTransaction()); // the node may have dropped it
            transfer.rebroadcast();
        }
        return false;
    }

    private void settle(ChainTransfer transfer, Receipt receipt) {
        if (chain.latestBlock() - receipt.blockNumber() + 1 < properties.confirmations()) {
            return;
        }
        if (receipt.succeeded()) {
            confirm(transfer, receipt.hash(), receipt.blockNumber());
        } else if (chain.isPaid(transfer.getReference())) {
            // An earlier signing of this payment got there first
            confirm(transfer, null, null);
        } else {
            fail(transfer, "The transaction was reverted on-chain");
        }
    }

    private void startAgain(ChainTransfer transfer) {
        if (chain.isPaid(transfer.getReference())) {
            confirm(transfer, null, null);
        } else {
            log.warn("Nonce {} of chain transfer {} was used by another transaction; signing again",
                    transfer.getNonce(), transfer.getId());
            transfer.unsign();
        }
    }

    /* The same nonce with higher fees: the node accepts it only if both fees rise by a tenth. */
    private void replace(ChainTransfer transfer) {
        Fees current = chain.currentFees();
        Fees higher = new Fees(
                Math.max(current.maxPriorityFeePerGas(), bump(transfer.getMaxPriorityFee())),
                Math.max(current.maxFeePerGas(), bump(transfer.getMaxFeePerGas())));
        SignedTransaction signed = chain.sign(payout(transfer), transfer.getNonce(), transfer.getGasLimit(), higher);
        transfer.signed(transfer.getNonce(), transfer.getGasLimit(), higher, signed);
        log.info("Chain transfer {} was not mined in time; offering higher fees", transfer.getId());
    }

    private static long bump(long fee) {
        return Math.addExact(fee, fee / 8 + 1);
    }

    private Optional<Receipt> findReceipt(ChainTransfer transfer) {
        return transfer.hashes().stream().map(chain::receipt).flatMap(Optional::stream).findFirst();
    }

    private void confirm(ChainTransfer transfer, String hash, Long block) {
        transfer.confirmed(hash, block);
        payments.settleOnchain(transfer.getTransactionId(), transfer.getTxHash());
        log.info("Chain transfer {} confirmed", transfer.getId());
    }

    private void fail(ChainTransfer transfer, String reason) {
        transfer.failed(reason);
        payments.reverseOnchain(transfer.getTransactionId(), transfer.getTxHash(), reason);
        log.warn("Chain transfer {} failed and was reversed: {}", transfer.getId(), reason);
    }

    private static Payout payout(ChainTransfer transfer) {
        BigInteger wei = Convert.toWei(transfer.getAmount(), Convert.Unit.ETHER).toBigIntegerExact();
        return new Payout(transfer.getReference(), transfer.getToAddress(), wei);
    }

    private void postpone(Long id, String reason) {
        inTransaction.executeWithoutResult(status -> transfers.lock(id)
                .filter(transfer -> !transfer.getStatus().isFinal())
                .ifPresent(transfer -> transfer.postpone(reason,
                        Duration.ofSeconds(Math.min(300, 1L << Math.min(transfer.getAttempts(), 9))))));
    }
}
