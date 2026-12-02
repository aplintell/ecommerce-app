package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
class AccountServiceIntegrationTest {

    private static final String RAW_S3CRET = "s3cret-pass";
    private static final String RAW_OTHER = "an0ther-pass";
    private static final String COUNT_BY_EMAIL = "select count(*) from user_account where email = ?";
    private static final String DOMAIN = "@example.com";

    @Autowired
    private AccountService accountService;

    @Autowired
    private UserAccountRepository repository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void registerShouldStoreNormalisedEmailAndBcryptHash() {
        String id = UUID.randomUUID().toString();
        String normalized = "mixed.case-" + id + DOMAIN;

        UserAccount registered = accountService.register("  Mixed.Case-" + id + "@Example.COM ", RAW_S3CRET);

        assertThat(registered.getId()).isNotNull();
        UserAccount stored = repository.findByEmail(normalized).orElseThrow();
        String hash = stored.getPasswordHash();
        assertThat(hash).startsWith("{bcrypt}").isNotEqualTo(RAW_S3CRET);
        assertThat(passwordEncoder.matches(RAW_S3CRET, hash)).isTrue();
        assertThat(stored.getCreatedAt()).isNotNull();
        Long count = jdbc.queryForObject(COUNT_BY_EMAIL, Long.class, normalized);
        assertThat(count).isEqualTo(1L);
    }

    @Test
    void registerShouldRejectACaseOrSpaceVariantOfAnExistingEmail() {
        String id = UUID.randomUUID().toString();
        String normalized = "mixed.case-" + id + DOMAIN;
        accountService.register(normalized, RAW_S3CRET);
        String hashBefore = repository.findByEmail(normalized).orElseThrow().getPasswordHash();
        String variant = " MIXED.case-" + id + DOMAIN;

        assertThatThrownBy(() -> accountService.register(variant, RAW_OTHER))
                .isInstanceOf(DuplicateEmailException.class)
                .hasMessage("Email already registered")
                .message().doesNotContain(id);

        Long count = jdbc.queryForObject(COUNT_BY_EMAIL, Long.class, normalized);
        assertThat(count).isEqualTo(1L);
        assertThat(repository.findByEmail(normalized).orElseThrow().getPasswordHash()).isEqualTo(hashBefore);
    }
}
