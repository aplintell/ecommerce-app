package com.example.ecommerce.auth;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoginTokenRepository extends JpaRepository<LoginToken, Long> {

    Optional<LoginToken> findByTokenHash(String tokenHash);

    /** Marks every unused token of the user as used, so that only a newer token can log in. */
    @Modifying
    @Query("update LoginToken t set t.usedAt = :now where t.userId = :userId and t.usedAt is null")
    int invalidateUnusedForUser(@Param("userId") Long userId, @Param("now") Instant now);

    /**
     * Uses up the token if it is still unused and unexpired. The check and the write are one statement,
     * so of two parallel calls only one gets an update count of 1.
     */
    @Modifying
    @Query("update LoginToken t set t.usedAt = :now where t.id = :id and t.usedAt is null and t.expiresAt > :now")
    int consume(@Param("id") Long id, @Param("now") Instant now);
}
