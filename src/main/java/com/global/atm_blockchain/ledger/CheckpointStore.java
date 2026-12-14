package com.global.atm_blockchain.ledger;

import java.util.List;

/**
 * Somewhere outside the database for checkpoints. Whoever can rewrite the whole ledger in
 * the database still cannot change what was written here.
 */
public interface CheckpointStore {

    /** Oldest first. */
    List<Checkpoint> read();

    void append(Checkpoint checkpoint);
}
