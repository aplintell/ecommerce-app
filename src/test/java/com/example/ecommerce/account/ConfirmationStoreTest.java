package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
class ConfirmationStoreTest {

    private static final Instant ATTEMPT_CREATED_AT = Instant.parse("2026-12-03T10:02:30.123456Z");
    private static final String GOOD_SECRET = "Zq9#x123";
    private static final String OTHER_SECRET = "Other#9876";
    private static final String COUNT_TOKENS = "SELECT COUNT(*) FROM confirmation_token "
            + "WHERE pending_registration_id = ?";

    @Autowired
    private ConfirmationStore store;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder encoder;

    @Test
    void issueForShouldStoreOnlyTheHashForTwentyFourHours() {
        long attemptId = insertAttempt(uniqueEmail(), "x", ATTEMPT_CREATED_AT, daysFromNow(7));

        String raw = store.issueFor(attemptId);

        assertThat(jdbc.queryForObject(COUNT_TOKENS, Integer.class, attemptId))
                .as("one token row for the attempt")
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM confirmation_token "
                + "WHERE pending_registration_id = ?", String.class, attemptId))
                .isEqualTo(TokenCodec.sha256Hex(raw))
                .doesNotContain(raw);
        LocalDateTime createdAt = jdbc.queryForObject("SELECT created_at FROM confirmation_token "
                + "WHERE pending_registration_id = ?", LocalDateTime.class, attemptId);
        LocalDateTime expiresAt = jdbc.queryForObject("SELECT expires_at FROM confirmation_token "
                + "WHERE pending_registration_id = ?", LocalDateTime.class, attemptId);
        assertThat(Duration.between(createdAt.toInstant(ZoneOffset.UTC), expiresAt.toInstant(ZoneOffset.UTC)))
                .isEqualTo(Duration.ofHours(24));
    }

    @Test
    void issueForShouldNotOutliveTheAttempt() {
        Instant attemptExpiresAt = Instant.now().plus(Duration.ofHours(2)).truncatedTo(ChronoUnit.MICROS);
        long attemptId = insertAttempt(uniqueEmail(), "x", ATTEMPT_CREATED_AT, attemptExpiresAt);

        store.issueFor(attemptId);

        List<LocalDateTime> expiries = jdbc.queryForList("SELECT expires_at FROM confirmation_token "
                + "WHERE pending_registration_id = ?", LocalDateTime.class, attemptId);
        assertThat(expiries).as("token rows for the attempt").hasSize(1);
        assertThat(expiries.get(0)).isEqualTo(utc(attemptExpiresAt));
    }

    @Test
    void issueForShouldInvalidateOnlyThatAttemptsOlderTokens() {
        String email = uniqueEmail();
        long attemptA = insertAttempt(email, "x", ATTEMPT_CREATED_AT, daysFromNow(7));
        long attemptB = insertAttempt(email, "y", ATTEMPT_CREATED_AT, daysFromNow(7));
        store.issueFor(attemptA);
        store.issueFor(attemptB);

        store.issueFor(attemptA);

        List<LocalDateTime> tokensOfA = invalidatedAt(attemptA);
        assertThat(tokensOfA).as("two tokens for attempt A").hasSize(2);
        assertThat(tokensOfA.get(0)).as("older token of A is invalidated").isNotNull();
        assertThat(tokensOfA.get(1)).as("newest token of A stays usable").isNull();
        List<LocalDateTime> tokensOfB = invalidatedAt(attemptB);
        assertThat(tokensOfB).as("one token for attempt B").hasSize(1);
        assertThat(tokensOfB.get(0)).as("another attempt's token is untouched").isNull();
    }

    @Test
    void issueForShouldRejectAnAttemptThatIsNotLive() {
        long missingId = -1L;
        long expiredId = insertAttempt(uniqueEmail(), "x", Instant.now().minus(Duration.ofDays(8)),
                Instant.now().minus(Duration.ofHours(1)));

        assertThatThrownBy(() -> store.issueFor(missingId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Pending registration " + missingId + " is not live");
        assertThatThrownBy(() -> store.issueFor(expiredId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Pending registration " + expiredId + " is not live");
        assertThat(jdbc.queryForObject(COUNT_TOKENS, Integer.class, expiredId)).isZero();
    }

    @Test
    void findPendingShouldReturnTheEmailAndAttemptTime() {
        String email = uniqueEmail();
        long attemptId = insertAttempt(email, "x", ATTEMPT_CREATED_AT, daysFromNow(7));
        String raw = store.issueFor(attemptId);

        assertThat(store.findPending(TokenCodec.sha256Hex(raw))).hasValueSatisfying(pending -> {
            assertThat(pending.email()).isEqualTo(email);
            assertThat(pending.requestedAt()).isEqualTo(ATTEMPT_CREATED_AT);
        });
    }

    @Test
    void findPendingShouldIgnoreUsedInvalidatedAndExpiredTokens() {
        String usedHash = issuedHash();
        String invalidatedHash = issuedHash();
        String expiredHash = issuedHash();
        assertThat(store.findPending(usedHash)).as("usable before the change").isPresent();
        assertThat(store.findPending(invalidatedHash)).as("usable before the change").isPresent();
        assertThat(store.findPending(expiredHash)).as("usable before the change").isPresent();
        LocalDateTime now = utc(Instant.now());
        jdbc.update("UPDATE confirmation_token SET used_at = ? WHERE token_hash = ?", now, usedHash);
        jdbc.update("UPDATE confirmation_token SET invalidated_at = ? WHERE token_hash = ?", now, invalidatedHash);
        jdbc.update("UPDATE confirmation_token SET expires_at = ? WHERE token_hash = ?",
                utc(Instant.now().minus(Duration.ofHours(1))), expiredHash);

        assertThat(store.findPending(usedHash)).as("used").isEmpty();
        assertThat(store.findPending(invalidatedHash)).as("invalidated").isEmpty();
        assertThat(store.findPending(expiredHash)).as("expired").isEmpty();
    }

    @Test
    void claimShouldCreateTheAccountFromThatAttemptsHash() {
        String email = uniqueEmail();
        long first = insertAttempt(email, encoder.encode(GOOD_SECRET), ATTEMPT_CREATED_AT, daysFromNow(7));
        insertAttempt(email, encoder.encode(OTHER_SECRET), ATTEMPT_CREATED_AT, daysFromNow(7));
        String raw = store.issueFor(first);

        assertThat(store.claimAndCreateAccount(TokenCodec.sha256Hex(raw))).hasValueSatisfying(result -> {
            assertThat(result.attemptId()).isEqualTo(first);
            assertThat(result.email()).isEqualTo(email);
            assertThat(result.created()).isTrue();
        });

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE email = ?", Integer.class, email))
                .isEqualTo(1);
        String storedHash = jdbc.queryForObject("SELECT password_hash FROM user_account WHERE email = ?",
                String.class, email);
        assertThat(encoder.matches(GOOD_SECRET, storedHash)).as("the confirmed attempt's secret").isTrue();
        assertThat(encoder.matches(OTHER_SECRET, storedHash)).as("the other attempt's secret").isFalse();
    }

    @Test
    void claimShouldBeSingleUse() {
        String hash = issuedHash();

        assertThat(store.claimAndCreateAccount(hash)).as("first claim").isPresent();

        assertThat(store.claimAndCreateAccount(hash)).as("second claim").isEmpty();
    }

    @Test
    void claimShouldRejectInvalidatedAndExpiredTokens() {
        String invalidatedHash = issuedHash();
        String expiredHash = issuedHash();
        assertThat(store.findPending(invalidatedHash)).as("usable before the change").isPresent();
        assertThat(store.findPending(expiredHash)).as("usable before the change").isPresent();
        jdbc.update("UPDATE confirmation_token SET invalidated_at = ? WHERE token_hash = ?",
                utc(Instant.now()), invalidatedHash);
        jdbc.update("UPDATE confirmation_token SET expires_at = ? WHERE token_hash = ?",
                utc(Instant.now().minus(Duration.ofHours(1))), expiredHash);

        assertThat(store.claimAndCreateAccount(invalidatedHash)).as("invalidated").isEmpty();
        assertThat(store.claimAndCreateAccount(expiredHash)).as("expired").isEmpty();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account u JOIN pending_registration p "
                + "ON p.email = u.email JOIN confirmation_token t ON t.pending_registration_id = p.id "
                + "WHERE t.token_hash IN (?, ?)", Integer.class, invalidatedHash, expiredHash))
                .as("no account for either address")
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM confirmation_token "
                + "WHERE token_hash IN (?, ?) AND used_at IS NOT NULL", Integer.class, invalidatedHash, expiredHash))
                .as("neither token marked used")
                .isZero();
    }

    @Test
    void claimForAnExistingAccountShouldCreateNothing() {
        String email = uniqueEmail();
        String existingHash = "H0";
        LocalDateTime existingCreatedAt = utc(Instant.parse("2026-12-03T10:00:00.123456Z"));
        jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                email, existingHash, existingCreatedAt);
        Long existingId = jdbc.queryForObject("SELECT id FROM user_account WHERE email = ?", Long.class, email);
        long attemptId = insertAttempt(email, encoder.encode(GOOD_SECRET), ATTEMPT_CREATED_AT, daysFromNow(7));
        String raw = store.issueFor(attemptId);

        assertThat(store.claimAndCreateAccount(TokenCodec.sha256Hex(raw))).hasValueSatisfying(result -> {
            assertThat(result.email()).isEqualTo(email);
            assertThat(result.created()).isFalse();
        });

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE email = ?", Integer.class, email))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT id FROM user_account WHERE email = ?", Long.class, email))
                .isEqualTo(existingId);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM user_account WHERE email = ?",
                String.class, email)).isEqualTo(existingHash);
        assertThat(jdbc.queryForObject("SELECT created_at FROM user_account WHERE email = ?",
                LocalDateTime.class, email)).isEqualTo(existingCreatedAt);
    }

    private String issuedHash() {
        long attemptId = insertAttempt(uniqueEmail(), encoder.encode(GOOD_SECRET), ATTEMPT_CREATED_AT, daysFromNow(7));
        return TokenCodec.sha256Hex(store.issueFor(attemptId));
    }

    private List<LocalDateTime> invalidatedAt(long attemptId) {
        return jdbc.queryForList("SELECT invalidated_at FROM confirmation_token "
                + "WHERE pending_registration_id = ? ORDER BY id", LocalDateTime.class, attemptId);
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

    private static Instant daysFromNow(long days) {
        return Instant.now().plus(Duration.ofDays(days));
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String uniqueEmail() {
        return "confstore-" + UUID.randomUUID() + "@example.com";
    }
}
