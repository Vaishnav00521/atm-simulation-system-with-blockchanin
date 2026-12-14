package com.global.atm_blockchain.repository;

import com.global.atm_blockchain.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    /** Ignores case, like the unique index: "Asha" and "asha" are one person. */
    @Query("select u from User u where lower(u.username) = lower(:username)")
    Optional<User> findByUsername(@Param("username") String username);

    Optional<User> findByWebauthnUserHandle(byte[] webauthnUserHandle);

    /** 1 if this time step is newer than the last one used, 0 if the code is a repeat. */
    @Modifying
    @Query("update User u set u.totpLastStep = :step "
            + "where u.id = :id and (u.totpLastStep is null or u.totpLastStep < :step)")
    int useTotpStep(@Param("id") Long id, @Param("step") long step);

    @Modifying
    @Query("update User u set u.totpLastStep = null where u.id = :id")
    void clearTotpStep(@Param("id") Long id);

    @Modifying
    @Transactional
    @Query("update User u set u.password = :hash where u.id = :id")
    void changePassword(@Param("id") Long id, @Param("hash") String hash);
}
