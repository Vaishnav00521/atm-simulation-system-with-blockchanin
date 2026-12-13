package com.global.atm_blockchain.chain;

import com.global.atm_blockchain.auth.Tokens;
import com.global.atm_blockchain.model.Transaction;
import jakarta.persistence.*;
import org.web3j.utils.Numeric;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One on-chain payment owed. It is written in the same database transaction that debits
 * the ledger, and then carried out by {@link ChainOutbox}.
 */
@Entity
@Table(name = "chain_transfers")
public class ChainTransfer {

    public enum Status {
        /** Debited, not yet signed. */
        PENDING,
        /** Signed with a nonce, not yet accepted by a node. */
        SIGNED,
        /** A node has it; waiting to be mined and confirmed. */
        SUBMITTED,
        CONFIRMED,
        /** Not paid; the ledger debit has been reversed. */
        FAILED;

        boolean isFinal() {
            return this == CONFIRMED || this == FAILED;
        }
    }

    private static final int MAX_ERROR = 500;
    private static final int KEPT_HASHES = 20;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long transactionId;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false, length = 42)
    private String toAddress;

    @Column(nullable = false, updatable = false, precision = 38, scale = 18)
    private BigDecimal amount;

    /** The contract pays each reference once, however often it is sent. */
    @Column(nullable = false, updatable = false, length = 66)
    private String reference;

    @Column(nullable = false, updatable = false)
    private long chainId;

    @Column(nullable = false, updatable = false, length = 42)
    private String contractAddress;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.PENDING;

    private Long nonce;
    private Long gasLimit;
    private Long maxFeePerGas;

    @Column(name = "max_priority_fee")
    private Long maxPriorityFee;

    @Column(length = 2000)
    private String rawTransaction;

    @Column(length = 66)
    private String txHash;

    /** Earlier signings with the same nonce; any one of them may be the one mined. */
    @Column(length = 1400)
    private String replacedHashes;

    private Long blockNumber;

    @Column(nullable = false)
    private int attempts;

    @Column(length = MAX_ERROR)
    private String lastError;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime broadcastAt;
    private LocalDateTime submittedAt;
    private LocalDateTime completedAt;

    @Column(nullable = false)
    private LocalDateTime nextAttemptAt;

    protected ChainTransfer() {}

    public ChainTransfer(Transaction transaction, String toAddress, long chainId, String contractAddress) {
        this.transactionId = transaction.getId();
        this.userId = transaction.getUser().getId();
        this.toAddress = toAddress;
        this.amount = transaction.getAmount();
        this.reference = Numeric.toHexString(Tokens.randomBytes(32));
        this.chainId = chainId;
        this.contractAddress = contractAddress;
        this.createdAt = LocalDateTime.now();
        this.nextAttemptAt = createdAt;
    }

    void signed(long nonce, long gasLimit, ChainGateway.Fees fees, ChainGateway.SignedTransaction transaction) {
        if (txHash != null && !txHash.equals(transaction.hash())) {
            List<String> hashes = new ArrayList<>(replacedHashes());
            hashes.add(txHash);
            replacedHashes = String.join(",", hashes.subList(Math.max(0, hashes.size() - KEPT_HASHES), hashes.size()));
        }
        this.nonce = nonce;
        this.gasLimit = gasLimit;
        this.maxFeePerGas = fees.maxFeePerGas();
        this.maxPriorityFee = fees.maxPriorityFeePerGas();
        this.rawTransaction = transaction.raw();
        this.txHash = transaction.hash();
        this.status = Status.SIGNED;
        this.submittedAt = null;
        this.broadcastAt = null;
        succeededStep();
    }

    void submitted() {
        LocalDateTime now = LocalDateTime.now();
        status = Status.SUBMITTED;
        broadcastAt = now;
        if (submittedAt == null) {
            submittedAt = now;
        }
        succeededStep();
    }

    void rebroadcast() {
        broadcastAt = LocalDateTime.now();
    }

    /** Back to the start: what was signed can no longer be mined. */
    void unsign() {
        status = Status.PENDING;
        nonce = null;
        rawTransaction = null;
        submittedAt = null;
        broadcastAt = null;
        succeededStep();
    }

    void confirmed(String hash, Long block) {
        status = Status.CONFIRMED;
        if (hash != null) {
            txHash = hash;
        }
        blockNumber = block;
        completedAt = LocalDateTime.now();
        succeededStep();
    }

    void failed(String reason) {
        status = Status.FAILED;
        completedAt = LocalDateTime.now();
        lastError = shorten(reason);
    }

    void postpone(String reason, Duration delay) {
        attempts++;
        lastError = shorten(reason);
        nextAttemptAt = LocalDateTime.now().plus(delay);
    }

    private void succeededStep() {
        attempts = 0;
        lastError = null;
        nextAttemptAt = LocalDateTime.now();
    }

    List<String> replacedHashes() {
        return replacedHashes == null ? List.of() : List.of(replacedHashes.split(","));
    }

    /** Newest first: every hash under which this payment may have been mined. */
    List<String> hashes() {
        List<String> hashes = new ArrayList<>(replacedHashes());
        if (txHash != null) {
            hashes.add(txHash);
        }
        java.util.Collections.reverse(hashes);
        return hashes;
    }

    private static String shorten(String text) {
        return text == null || text.length() <= MAX_ERROR ? text : text.substring(0, MAX_ERROR);
    }

    public Long getId() { return id; }
    public Long getTransactionId() { return transactionId; }
    public Long getUserId() { return userId; }
    public String getToAddress() { return toAddress; }
    public BigDecimal getAmount() { return amount; }
    public String getReference() { return reference; }
    public long getChainId() { return chainId; }
    public String getContractAddress() { return contractAddress; }
    public Status getStatus() { return status; }
    public Long getNonce() { return nonce; }
    Long getGasLimit() { return gasLimit; }
    Long getMaxFeePerGas() { return maxFeePerGas; }
    Long getMaxPriorityFee() { return maxPriorityFee; }
    String getRawTransaction() { return rawTransaction; }
    public String getTxHash() { return txHash; }
    public Long getBlockNumber() { return blockNumber; }
    public int getAttempts() { return attempts; }
    public String getLastError() { return lastError; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    LocalDateTime getBroadcastAt() { return broadcastAt; }
    LocalDateTime getSubmittedAt() { return submittedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
}
