package com.global.atm_blockchain;

import com.global.atm_blockchain.chain.ChainGateway;
import com.global.atm_blockchain.chain.ChainUnavailableException;
import com.global.atm_blockchain.chain.PayoutRefusedException;

import java.math.BigInteger;
import java.util.*;

/** A node, mempool and contract in memory, with switches for the ways they go wrong. */
class FakeChain implements ChainGateway {

    record Tx(String hash, String raw, Payout payout, long nonce, Fees fees) {}

    long id;
    boolean down;
    boolean loseNextResponse;
    boolean refuse;
    boolean revertWhenMined;
    private long minedNonce;
    private long block;
    private final Map<String, Tx> signed = new HashMap<>();
    /** By nonce, the newest transaction sent for it. */
    private final Map<Long, Tx> mempool = new HashMap<>();
    private final Map<String, Receipt> receipts = new HashMap<>();
    private final Set<String> paid = new HashSet<>();
    final List<Payout> payouts = new ArrayList<>();
    final List<String> sent = new ArrayList<>();

    void reset(long chainId) {
        id = chainId;
        down = loseNextResponse = refuse = revertWhenMined = false;
        minedNonce = block = 0;
        signed.clear();
        mempool.clear();
        receipts.clear();
        paid.clear();
        payouts.clear();
        sent.clear();
    }

    /** Mines everything waiting, in nonce order. */
    void mine() {
        block++;
        while (mempool.containsKey(minedNonce)) {
            include(mempool.get(minedNonce));
        }
    }

    /** Mines this signing, which need not be the newest one for its nonce. */
    void mine(String hash) {
        block++;
        include(signed.values().stream().filter(tx -> tx.hash().equals(hash)).findFirst().orElseThrow());
    }

    /** Something else signed with the operator key took the next nonce. */
    void useNextNonceElsewhere() {
        block++;
        mempool.remove(minedNonce);
        minedNonce++;
    }

    void markPaid(String reference) {
        paid.add(reference);
    }

    void forgetMempool() {
        mempool.clear();
    }

    private void include(Tx tx) {
        boolean succeeded = !revertWhenMined && paid.add(tx.payout().reference());
        if (succeeded) {
            payouts.add(tx.payout());
        }
        receipts.put(tx.hash(), new Receipt(tx.hash(), succeeded, block));
        mempool.remove(tx.nonce());
        minedNonce = tx.nonce() + 1;
    }

    private void requireUp() {
        if (down) {
            throw new ChainUnavailableException("node down");
        }
    }

    @Override
    public long chainId() {
        requireUp();
        return id;
    }

    @Override
    public long pendingNonce() {
        requireUp();
        return mempool.keySet().stream().mapToLong(n -> n + 1).reduce(minedNonce, Math::max);
    }

    @Override
    public long minedNonce() {
        requireUp();
        return minedNonce;
    }

    @Override
    public Fees currentFees() {
        requireUp();
        return new Fees(1_000_000_000L, 3_000_000_000L);
    }

    @Override
    public long estimateGas(Payout payout) {
        requireUp();
        if (refuse || paid.contains(payout.reference())) {
            throw new PayoutRefusedException("execution reverted");
        }
        return 60_000;
    }

    @Override
    public SignedTransaction sign(Payout payout, long nonce, long gasLimit, Fees fees) {
        String raw = payout.reference() + ":" + nonce + ":" + fees.maxPriorityFeePerGas() + ":" + fees.maxFeePerGas();
        String hash = String.format("0x%064x", BigInteger.valueOf(signed.size() + 1));
        Tx tx = signed.computeIfAbsent(raw, r -> new Tx(hash, r, payout, nonce, fees));
        return new SignedTransaction(tx.hash(), tx.raw());
    }

    @Override
    public Broadcast broadcast(String rawTransaction) {
        requireUp();
        Tx tx = signed.get(rawTransaction);
        if (tx.nonce() < minedNonce) {
            return Broadcast.NONCE_USED;
        }
        mempool.put(tx.nonce(), tx);
        sent.add(tx.hash());
        if (loseNextResponse) {
            loseNextResponse = false;
            throw new ChainUnavailableException("timed out");
        }
        return Broadcast.ACCEPTED;
    }

    @Override
    public Optional<Receipt> receipt(String hash) {
        requireUp();
        return Optional.ofNullable(receipts.get(hash));
    }

    @Override
    public long latestBlock() {
        requireUp();
        return block;
    }

    @Override
    public boolean isPaid(String reference) {
        requireUp();
        return paid.contains(reference);
    }

    BigInteger totalPaidWei() {
        return payouts.stream().map(Payout::wei).reduce(BigInteger.ZERO, BigInteger::add);
    }
}
