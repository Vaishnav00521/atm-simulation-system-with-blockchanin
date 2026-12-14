package com.global.atm_blockchain.ledger;

import java.time.Instant;

/** "At this time the chain was this long and ended in this hash." */
public record Checkpoint(long seq, String hash, Instant at) {}
