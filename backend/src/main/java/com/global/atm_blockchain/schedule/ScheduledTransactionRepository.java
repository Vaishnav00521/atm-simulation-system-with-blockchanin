package com.global.atm_blockchain.schedule;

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

    /** Moves on only if nobody else already has, so that one run is dealt with once. Returns 1 for the one that did. */
    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.nextExecutionTime = :next " +
           "where s.id = :id and s.nextExecutionTime = :expected")
    int advance(@Param("id") Long id, @Param("expected") LocalDateTime expected, @Param("next") LocalDateTime next);

    /** Returns 1 only the first time, so that a schedule is switched off, and said so, once. */
    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.active = false where s.id = :id and s.active = true")
    int deactivate(@Param("id") Long id);

    /** Runs of money leaving within the next stretch that nobody has been told about yet. */
    @Query("select s from ScheduledTransaction s join fetch s.user " +
           "where s.active = true and s.type <> 'DEPOSIT' and s.nextExecutionTime > :now " +
           "and s.nextExecutionTime <= :until " +
           "and (s.notifiedFor is null or s.notifiedFor <> s.nextExecutionTime) order by s.nextExecutionTime, s.id")
    List<ScheduledTransaction> findToAnnounce(@Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    /** Returns 1 for the one caller that gets to write the notice for this run. */
    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.notifiedFor = s.nextExecutionTime " +
           "where s.id = :id and s.active = true and (s.notifiedFor is null or s.notifiedFor <> s.nextExecutionTime)")
    int claimAnnouncement(@Param("id") Long id);

    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.skipNext = true where s.id = :id and s.active = true")
    int markSkipNext(@Param("id") Long id);

    @Transactional
    @Modifying
    @Query("update ScheduledTransaction s set s.skipNext = false where s.id = :id and s.skipNext = true")
    int clearSkipNext(@Param("id") Long id);
}
