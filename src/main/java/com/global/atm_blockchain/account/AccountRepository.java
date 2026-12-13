package com.global.atm_blockchain.account;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByUserIdAndCurrency(Long userId, CurrencyCode currency);

    /** SELECT ... FOR UPDATE: holds the row until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.userId = :userId and a.currency = :currency")
    Optional<Account> lock(@Param("userId") Long userId, @Param("currency") CurrencyCode currency);
}
