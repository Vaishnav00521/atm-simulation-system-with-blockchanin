package com.global.atm_blockchain.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PasskeyRepository extends JpaRepository<Passkey, Long> {

    @Query("select p from Passkey p join fetch p.user u where u.username = :username order by p.id")
    List<Passkey> findByUsername(@Param("username") String username);

    @Query("select p from Passkey p join fetch p.user where p.credentialId = :credentialId")
    Optional<Passkey> findByCredentialId(@Param("credentialId") byte[] credentialId);

    Optional<Passkey> findByIdAndUser_Id(Long id, Long userId);

    List<Passkey> findByUser_IdOrderById(Long userId);

    boolean existsByUser_Id(Long userId);
}
