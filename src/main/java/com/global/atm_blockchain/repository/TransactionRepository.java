package com.global.atm_blockchain.repository;

import com.global.atm_blockchain.model.Transaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Reading transactions. Every query is for one user, taken from the signed-in session, and
 * covers money going out (payer) and coming in (payee).
 */
public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    String MINE = "(t.payer.id = :userId or t.payee.id = :userId)";

    @EntityGraph(attributePaths = {"payer", "payee"})
    @Query("select t from Transaction t where " + MINE + " order by t.createdAt desc, t.id desc")
    List<Transaction> findAllFor(@Param("userId") Long userId);

    @EntityGraph(attributePaths = {"payer", "payee"})
    @Query("select t from Transaction t where " + MINE + " order by t.createdAt desc, t.id desc limit 5")
    List<Transaction> findLatestFor(@Param("userId") Long userId);

    @EntityGraph(attributePaths = {"payer", "payee"})
    @Query("select t from Transaction t where t.id = :id and " + MINE)
    Optional<Transaction> findByIdFor(@Param("id") Long id, @Param("userId") Long userId);

    /** One user's history; a null type means "any". */
    @EntityGraph(attributePaths = {"payer", "payee"})
    @Query(value = "select t from Transaction t where " + MINE + " and (:type is null or t.type = :type)",
            countQuery = "select count(t) from Transaction t where " + MINE
                    + " and (:type is null or t.type = :type)")
    Page<Transaction> search(@Param("userId") Long userId, @Param("type") String type, Pageable pageable);

    /** Money that left the user's account since a time. */
    @Query("select coalesce(sum(t.amount), 0) from Transaction t "
            + "where t.payer.id = :userId and t.createdAt >= :since")
    BigDecimal sumOutgoing(@Param("userId") Long userId, @Param("since") Instant since);
}
