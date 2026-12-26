package com.fadli.fintrack.auth.repository;

import com.fadli.fintrack.auth.entity.AuthCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface AuthCodeRepository extends JpaRepository<AuthCode, Long> {

    @Query("SELECT c FROM AuthCode c JOIN FETCH c.user WHERE c.codeHash = :codeHash")
    Optional<AuthCode> findByCodeHashWithUser(@Param("codeHash") String codeHash);

    @Modifying
    @Query("UPDATE AuthCode c SET c.consumedAt = :now WHERE c.id = :id AND c.consumedAt IS NULL AND c.expiresAt > :now")
    int markConsumedIfValid(@Param("id") Long id, @Param("now") Instant now);
}
