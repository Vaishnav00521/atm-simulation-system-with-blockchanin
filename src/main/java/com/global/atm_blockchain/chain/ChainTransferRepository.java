package com.global.atm_blockchain.chain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ChainTransferRepository extends JpaRepository<ChainTransfer, Long> {

    /** Unfinished payments that are due, oldest first. */
    @Query("select t.id from ChainTransfer t where t.nextAttemptAt <= :now and t.status in "
            + "(com.global.atm_blockchain.chain.ChainTransfer.Status.PENDING, "
            + "com.global.atm_blockchain.chain.ChainTransfer.Status.SIGNED, "
            + "com.global.atm_blockchain.chain.ChainTransfer.Status.SUBMITTED) order by t.id")
    List<Long> findDue(@Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from ChainTransfer t where t.id = :id")
    Optional<ChainTransfer> lock(@Param("id") Long id);

    /** The highest nonce held by a payment that has not finished. */
    @Query("select max(t.nonce) from ChainTransfer t where t.status in "
            + "(com.global.atm_blockchain.chain.ChainTransfer.Status.SIGNED, "
            + "com.global.atm_blockchain.chain.ChainTransfer.Status.SUBMITTED)")
    Long highestNonceInFlight();

    /** Held until the transaction ends, so that only one nonce is being chosen at a time. */
    @Query(value = "select name from chain_locks where name = 'nonce' for update", nativeQuery = true)
    String lockNonces();

    List<ChainTransfer> findTop50ByUserIdOrderByIdDesc(Long userId);

    Optional<ChainTransfer> findByTransactionId(Long transactionId);
}
