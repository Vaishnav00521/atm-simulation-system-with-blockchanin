package com.global.atm_blockchain.repository;

import com.global.atm_blockchain.model.Transaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    List<Transaction> findByUser_UsernameOrderByTimestampDescIdDesc(String username);

    Optional<Transaction> findByIdAndUser_Username(Long id, String username);

    Optional<Transaction> findByUser_IdAndIdempotencyKey(Long userId, String idempotencyKey);

    /** One user's history; a null filter means "any". */
    @Query("select t from Transaction t where t.user.username = :username " +
           "and (:currency is null or t.currency = :currency) " +
           "and (:type is null or t.type = :type)")
    Page<Transaction> search(@Param("username") String username,
                             @Param("currency") String currency,
                             @Param("type") String type,
                             Pageable pageable);

    /** Money that left the user's account in one currency since a time. */
    @Query("select coalesce(sum(t.amount), 0) from Transaction t " +
           "where t.user.id = :userId and t.currency = :currency " +
           "and t.direction = 'OUT' and t.status in ('SUCCESS', 'PENDING') and t.timestamp >= :since")
    BigDecimal sumOutgoing(@Param("userId") Long userId,
                           @Param("currency") String currency,
                           @Param("since") LocalDateTime since);

    List<Transaction> findTop5ByUser_UsernameOrderByTimestampDescIdDesc(String username);
}
