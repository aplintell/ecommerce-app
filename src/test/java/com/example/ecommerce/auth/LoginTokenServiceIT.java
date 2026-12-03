package com.example.ecommerce.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Token rules against the real Flyway schema. Not transactional on purpose: every service call commits.
 */
@SpringBootTest
class LoginTokenServiceIT {

    @Autowired
    private LoginTokenService tokens;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private JdbcTemplate jdbc;

    private AppUser demo;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from login_token");
        demo = users.findByEmail("demo@example.com").orElseThrow();
    }

    @Test
    void issueStoresOnlySha256Hash() throws Exception {
        String raw = tokens.issue(demo).raw();

        Map<String, Object> row = jdbc.queryForMap("select * from login_token");
        assertThat(row.get("token_hash")).isEqualTo(sha256Hex(raw));
        assertThat(row.get("user_id")).isEqualTo(demo.getId());
        assertThat(row.get("used_at")).isNull();
        assertThat(row.values()).allSatisfy(value -> assertThat(String.valueOf(value)).doesNotContain(raw));
    }

    @Test
    void rawTokenIsUrlSafeAnd43Chars() {
        String first = tokens.issue(demo).raw();
        String second = tokens.issue(demo).raw();

        assertThat(first).matches("[A-Za-z0-9_-]{43}");
        assertThat(Base64.getUrlDecoder().decode(first)).hasSize(32);
        assertThat(second).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(first);
    }

    @Test
    void tokenExpiresAfter15Minutes() {
        LocalDateTime before = utcNow().minusSeconds(1);
        LoginTokenService.IssuedToken issued = tokens.issue(demo);
        LocalDateTime after = utcNow().plusSeconds(1);

        LocalDateTime createdAt = column("created_at", issued.raw());
        LocalDateTime expiresAt = column("expires_at", issued.raw());
        assertThat(createdAt).isBetween(before, after);
        assertThat(Duration.between(createdAt, expiresAt)).isEqualTo(Duration.ofMinutes(15));
        assertThat(issued.expiresAt()).isEqualTo(expiresAt.toInstant(ZoneOffset.UTC));
    }

    @Test
    void validateDoesNotUseUpTheToken() {
        String raw = tokens.issue(demo).raw();

        assertThat(tokens.validate(raw)).isTrue();
        assertThat(tokens.validate(raw)).isTrue();
        assertThat(column("used_at", raw)).isNull();
        assertThat(tokens.consume(raw)).isPresent();
    }

    @Test
    void tokenCanBeConsumedOnlyOnce() {
        String raw = tokens.issue(demo).raw();

        assertThat(tokens.consume(raw)).get().extracting(AppUser::getId).isEqualTo(demo.getId());
        LocalDateTime usedAt = column("used_at", raw);
        assertThat(usedAt).isNotNull();

        assertThat(tokens.consume(raw)).isEmpty();
        assertThat(tokens.validate(raw)).isFalse();
        assertThat(column("used_at", raw)).isEqualTo(usedAt);
    }

    @RepeatedTest(5)
    void parallelConsumeOfOneTokenSucceedsOnlyOnce() throws Exception {
        String raw = tokens.issue(demo).raw();

        List<Boolean> results = runInParallel(8, () -> tokens.consume(raw).isPresent());

        assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
    }

    @Test
    void expiredTokenIsRejected() {
        String raw = tokens.issue(demo).raw();
        jdbc.update("update login_token set expires_at = ?", utcNow().minusSeconds(1));

        assertThat(tokens.validate(raw)).isFalse();
        assertThat(tokens.consume(raw)).isEmpty();
        assertThat(column("used_at", raw)).isNull();
    }

    @Test
    void newTokenInvalidatesOlderOne() {
        String older = tokens.issue(demo).raw();
        String newer = tokens.issue(demo).raw();

        assertThat(column("used_at", older)).isNotNull();
        assertThat(column("used_at", newer)).isNull();
        assertThat(tokens.validate(older)).isFalse();
        assertThat(tokens.consume(older)).isEmpty();
        assertThat(tokens.consume(newer)).isPresent();
    }

    @Test
    void newTokenLeavesOtherUsersTokensAlone() {
        AppUser other = users.findByEmail("disabled@example.com").orElseThrow();
        String othersToken = tokens.issue(other).raw();

        tokens.issue(demo);

        assertThat(column("used_at", othersToken)).isNull();
    }

    @RepeatedTest(5)
    void parallelIssueLeavesOnlyOneLiveToken() throws Exception {
        runInParallel(8, () -> tokens.issue(demo));

        assertThat(jdbc.queryForObject("select count(*) from login_token", Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("select count(*) from login_token where used_at is null", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void unknownTokenIsRejected() {
        String real = tokens.issue(demo).raw();
        String unknown = "A".repeat(43);

        for (String bad : new String[] {unknown, "short", "!".repeat(43), real + "x", " " + real, "", null}) {
            assertThat(tokens.validate(bad)).as("validate %s", bad).isFalse();
            assertThat(tokens.consume(bad)).as("consume %s", bad).isEmpty();
        }
        assertThat(column("used_at", real)).isNull();
    }

    private LocalDateTime column(String name, String raw) {
        try {
            return jdbc.queryForObject("select " + name + " from login_token where token_hash = ?",
                    (rs, i) -> rs.getObject(1, LocalDateTime.class), sha256Hex(raw));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static String sha256Hex(String raw) throws java.security.NoSuchAlgorithmException {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    private static <T> List<T> runInParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }
}
