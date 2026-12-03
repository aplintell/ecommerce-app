package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

@SpringBootTest
class ConfirmationSchemaTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-03T10:00:00Z");
    private static final Instant EXPIRES_AT = CREATED_AT.plus(Duration.ofDays(7));
    private static final String INSERT_ACCOUNT = "INSERT INTO user_account "
            + "(email, password_hash, created_at) VALUES (?, ?, ?)";
    private static final String INSERT_TOKEN = "INSERT INTO confirmation_token "
            + "(pending_registration_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?)";
    private static final String COUNT_TOKENS = "SELECT COUNT(*) FROM confirmation_token "
            + "WHERE pending_registration_id = ?";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void userAccountEmailShouldBeUnique() {
        assertV4AndV5Applied();
        String email = uniqueEmail();
        jdbc.update(INSERT_ACCOUNT, email, "h1", utc(CREATED_AT));

        assertThatThrownBy(() -> jdbc.update(INSERT_ACCOUNT, email, "h2", utc(CREATED_AT)))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void tokenHashShouldBeUnique() {
        assertV4AndV5Applied();
        long attemptId = insertAttempt(uniqueEmail(), "x", CREATED_AT, EXPIRES_AT);
        String hash = uniqueHash();
        insertToken(attemptId, hash);

        assertThatThrownBy(() -> insertToken(attemptId, hash))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void tokenShouldRequireAnExistingAttempt() {
        assertV4AndV5Applied();
        long missingAttemptId = -1L;

        assertThatThrownBy(() -> insertToken(missingAttemptId, uniqueHash()))
                .as("foreign key to pending_registration")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingAnAttemptShouldDeleteItsTokens() {
        assertV4AndV5Applied();
        long attemptId = insertAttempt(uniqueEmail(), "x", CREATED_AT, EXPIRES_AT);
        insertToken(attemptId, uniqueHash());
        insertToken(attemptId, uniqueHash());
        assertThat(jdbc.queryForObject(COUNT_TOKENS, Integer.class, attemptId)).isEqualTo(2);

        jdbc.update("DELETE FROM pending_registration WHERE id = ?", attemptId);

        assertThat(jdbc.queryForObject(COUNT_TOKENS, Integer.class, attemptId))
                .as("ON DELETE CASCADE removes the attempt's tokens")
                .isZero();
    }

    private void assertV4AndV5Applied() {
        assertMigrationApplied("4", "create user account");
        assertMigrationApplied("5", "create confirmation token");
    }

    private void assertMigrationApplied(String version, String description) {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = ? and success = true "
                        + "and description = ?", Integer.class, version, description))
                .as("Flyway V" + version + " " + description + " applied")
                .isEqualTo(1);
    }

    private void insertToken(long attemptId, String hash) {
        jdbc.update(INSERT_TOKEN, attemptId, hash, utc(CREATED_AT), utc(CREATED_AT.plus(Duration.ofHours(24))));
    }

    // inserts a pending attempt directly; returns its id
    private long insertAttempt(String email, String hash, Instant createdAt, Instant expiresAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO pending_registration "
                    + "(email, password_hash, created_at, expires_at) VALUES (?, ?, ?, ?)", new String[] {"id"});
            ps.setString(1, email);
            ps.setString(2, hash);
            ps.setObject(3, LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC));
            ps.setObject(4, LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String uniqueHash() {
        String hex = UUID.randomUUID().toString().replace("-", "");
        return hex + hex;
    }

    private static String uniqueEmail() {
        return "confschema-" + UUID.randomUUID() + "@example.com";
    }
}
