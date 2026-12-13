package com.global.atm_blockchain.account;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/** Deliberately offers no delete or update: the ledger is append-only. */
public interface LedgerEntryRepository extends Repository<LedgerEntry, Long> {

    LedgerEntry save(LedgerEntry entry);

    Optional<LedgerEntry> findByTransactionId(Long transactionId);

    List<LedgerEntry> findByAccountIdOrderById(Long accountId);
}
