package com.global.atm_blockchain.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface RecoveryCodeRepository extends JpaRepository<RecoveryCode, Long> {

    /** 1 if the code was unused and is now spent, 0 otherwise. */
    @Modifying
    @Query("update RecoveryCode c set c.usedAt = :now "
            + "where c.userId = :userId and c.codeHash = :hash and c.usedAt is null")
    int spend(@Param("userId") Long userId, @Param("hash") String hash, @Param("now") LocalDateTime now);

    @Modifying
    @Query("delete from RecoveryCode c where c.userId = :userId")
    void deleteAllFor(@Param("userId") Long userId);

    long countByUserIdAndUsedAtIsNull(Long userId);
}
