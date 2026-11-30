package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
class AccountServiceTest {

    private static final String RAW_PASSWORD = "s3cret-pass";

    @Autowired
    private AccountService accountService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    private static String uniqueId() {
        return UUID.randomUUID().toString();
    }

    private int countByEmail(String email) {
        return jdbc.queryForObject("select count(*) from user_account where email = ?", Integer.class, email);
    }

    @Test
    void registerShouldStoreNormalisedEmailAndBcryptHash() {
        String id = uniqueId();
        String expectedEmail = "mixed.case-" + id + "@example.com";

        UserAccount saved = accountService.register("  Mixed.Case-" + id + "@Example.COM ", RAW_PASSWORD);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getEmail()).isEqualTo(expectedEmail);
        assertThat(countByEmail(expectedEmail)).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap(
                "select email, password_hash, created_at from user_account where email = ?", expectedEmail);
        String hash = (String) row.get("password_hash");
        assertThat(row.get("email")).isEqualTo(expectedEmail);
        assertThat(hash).startsWith("{bcrypt}").isNotEqualTo(RAW_PASSWORD).doesNotContain(RAW_PASSWORD);
        assertThat(passwordEncoder.matches(RAW_PASSWORD, hash)).isTrue();
        assertThat(row.get("created_at")).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    void registerShouldRejectDuplicateEmailIgnoringCaseAndSpaces() {
        String id = uniqueId();
        String email = "dup-" + id + "@example.com";
        accountService.register(email, RAW_PASSWORD);
        String hashBefore = jdbc.queryForObject(
                "select password_hash from user_account where email = ?", String.class, email);

        assertThatThrownBy(() -> accountService.register("  DUP-" + id + "@Example.com ", "other-pass-123"))
                .isInstanceOf(AccountService.DuplicateEmailException.class)
                .hasMessage("Email already registered")
                .hasMessageNotContaining(id);

        assertThat(countByEmail(email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select password_hash from user_account where email = ?", String.class,
                email)).isEqualTo(hashBefore);
    }

    @Test
    void registerShouldMapConcurrentUniqueViolationToDuplicateEmailException() {
        UserAccountRepository repository = mock(UserAccountRepository.class);
        when(repository.existsByEmail(any())).thenReturn(false);
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_user_account_email"));
        AccountService service = new AccountService(repository, new LengthLimitedPasswordEncoder(), Clock.systemUTC());

        assertThatThrownBy(() -> service.register("race-" + uniqueId() + "@example.com", RAW_PASSWORD))
                .isInstanceOf(AccountService.DuplicateEmailException.class);
    }

    @Test
    void passwordEncoderBeanShouldBeLengthLimitedBcryptEncoder() {
        PasswordEncoder encoder = context.getBean(PasswordEncoder.class);
        assertThat(encoder).isInstanceOf(LengthLimitedPasswordEncoder.class);

        assertThat(encoder.encode("x")).startsWith("{bcrypt}");
        String hash = encoder.encode(RAW_PASSWORD);
        assertThat(hash).startsWith("{bcrypt}");
        assertThat(encoder.matches(RAW_PASSWORD, hash)).isTrue();
        assertThat(encoder.matches("wrong-pass", hash)).isFalse();
        assertThat(encoder.matches(null, hash)).isFalse();
        assertThat(encoder.matches(RAW_PASSWORD, null)).isFalse();
        assertThat(encoder.matches("a".repeat(73), hash)).isFalse();
    }

    @Test
    void flywayShouldApplyUserAccountMigration() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = true and version = '3'",
                Integer.class);
        assertThat(applied).isEqualTo(1);
        // Queryable; no value assertion because test contexts may share the database.
        assertThat(jdbc.queryForObject("select count(*) from user_account", Integer.class)).isNotNull();
    }
}
