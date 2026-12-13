package com.global.atm_blockchain.repository;

import com.global.atm_blockchain.model.ScheduledTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ScheduledTransactionRepository extends JpaRepository<ScheduledTransaction, Long> {
    List<ScheduledTransaction> findByUser_Username(String username);

    Optional<ScheduledTransaction> findByIdAndUser_Username(Long id, String username);

    /** Loads the owner too: the job reads it outside any transaction. */
    @Query("select s from ScheduledTransaction s join fetch s.user " +
           "where s.active = true and s.nextExecutionTime <= :now order by s.nextExecutionTime, s.id")
    List<ScheduledTransaction> findDue(@Param("now") LocalDateTime now);

    // Targeted updates, so the job cannot undo a cancellation made while it was running
    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.nextExecutionTime = :next where s.id = :id")
    void reschedule(@Param("id") Long id, @Param("next") LocalDateTime next);

    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.active = false where s.id = :id")
    void deactivate(@Param("id") Long id);
}
