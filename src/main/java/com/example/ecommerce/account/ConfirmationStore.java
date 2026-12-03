package com.example.ecommerce.account;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirmation tokens and account creation in plain JDBC (auth-02 A1). Times are bound and read as UTC
 * {@link LocalDateTime}, the same wall-clock values Hibernate writes for {@link Instant} (A3).
 */
@Component
public class ConfirmationStore {

    static final Duration TOKEN_LIFETIME = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public ConfirmationStore(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Issues a new token for a live attempt and returns the raw token, which is stored only as its SHA-256 hash.
     * The attempt's older unused tokens are invalidated; other attempts' tokens are untouched.
     *
     * @throws IllegalStateException if the attempt does not exist or has expired (message holds only the id)
     */
    @Transactional
    public String issueFor(long pendingRegistrationId) {
        Instant now = now();
        List<LocalDateTime> expiries = jdbc.queryForList(
                "SELECT expires_at FROM pending_registration WHERE id = ? AND expires_at > ?",
                LocalDateTime.class, pendingRegistrationId, utc(now));
        if (expiries.isEmpty()) {
            throw new IllegalStateException("Pending registration " + pendingRegistrationId + " is not live");
        }
        Instant attemptExpiry = expiries.get(0).toInstant(ZoneOffset.UTC);
        Instant lifetimeEnd = now.plus(TOKEN_LIFETIME);
        Instant expiresAt = attemptExpiry.isBefore(lifetimeEnd) ? attemptExpiry : lifetimeEnd;

        jdbc.update("UPDATE confirmation_token SET invalidated_at = ? "
                + "WHERE pending_registration_id = ? AND used_at IS NULL AND invalidated_at IS NULL",
                utc(now), pendingRegistrationId);
        String raw = TokenCodec.generate(random);
        jdbc.update("INSERT INTO confirmation_token "
                + "(pending_registration_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?)",
                pendingRegistrationId, TokenCodec.sha256Hex(raw), utc(now), utc(expiresAt));
        return raw;
    }

    /** The email and attempt time for a usable token (not used, not invalidated, not expired). */
    @Transactional(readOnly = true)
    public Optional<PendingConfirmation> findPending(String tokenHash) {
        return jdbc.query("SELECT p.email, p.created_at FROM confirmation_token t "
                + "JOIN pending_registration p ON p.id = t.pending_registration_id "
                + "WHERE t.token_hash = ? AND t.used_at IS NULL AND t.invalidated_at IS NULL AND t.expires_at > ?",
                (rs, row) -> new PendingConfirmation(rs.getString(1),
                        rs.getObject(2, LocalDateTime.class).toInstant(ZoneOffset.UTC)),
                tokenHash, utc(now())).stream().findFirst();
    }

    /**
     * Claims a usable token (single use) and inserts the account with that attempt's hash. A duplicate key means the
     * account already exists: nothing is created or changed. Empty if the token was not usable.
     */
    @Transactional
    public Optional<ConfirmationResult> claimAndCreateAccount(String tokenHash) {
        Instant now = now();
        int claimed = jdbc.update("UPDATE confirmation_token SET used_at = ? "
                + "WHERE token_hash = ? AND used_at IS NULL AND invalidated_at IS NULL AND expires_at > ?",
                utc(now), tokenHash, utc(now));
        if (claimed == 0) {
            return Optional.empty();
        }
        Attempt attempt = jdbc.queryForObject("SELECT p.id, p.email, p.password_hash FROM confirmation_token t "
                + "JOIN pending_registration p ON p.id = t.pending_registration_id WHERE t.token_hash = ?",
                (rs, row) -> new Attempt(rs.getLong(1), rs.getString(2), rs.getString(3)), tokenHash);
        boolean created;
        try {
            jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                    attempt.email(), attempt.passwordHash(), utc(now));
            created = true;
        } catch (DuplicateKeyException e) {
            created = false;
        }
        return Optional.of(new ConfirmationResult(attempt.id(), attempt.email(), created));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private record Attempt(long id, String email, String passwordHash) {

        @Override
        public String toString() {
            return "Attempt[id=" + id + "]";
        }
    }
}
