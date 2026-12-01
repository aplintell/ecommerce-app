package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class UserAccountRepositoryTest {

    private static final String HASH = "{bcrypt}$2a$10$repositoryTestHashValue";
    private static final Instant CREATED_AT = Instant.parse("2026-12-02T10:00:00Z");

    @Autowired
    private UserAccountRepository repository;

    private static String uniqueEmail() {
        return "repo-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void findByEmailShouldReturnTheSavedAccount() {
        String email = uniqueEmail();
        repository.saveAndFlush(new UserAccount(email, HASH, CREATED_AT));

        Optional<UserAccount> found = repository.findByEmail(email);

        assertThat(found).isPresent().get()
                .extracting(UserAccount::getEmail, UserAccount::getPasswordHash)
                .containsExactly(email, HASH);
    }

    @Test
    void findByEmailShouldBeEmptyForAnUnknownEmail() {
        assertThat(repository.findByEmail(uniqueEmail())).isEmpty();
    }

    @Test
    void existsByEmailShouldReflectStoredRows() {
        String email = uniqueEmail();
        repository.saveAndFlush(new UserAccount(email, HASH, CREATED_AT));

        assertThat(repository.existsByEmail(email)).isTrue();
        assertThat(repository.existsByEmail(uniqueEmail())).isFalse();
    }

    @Test
    void uniqueKeyShouldRejectASecondRowWithTheSameEmail() {
        String email = uniqueEmail();
        repository.saveAndFlush(new UserAccount(email, HASH, CREATED_AT));
        UserAccount second = new UserAccount(email, HASH, CREATED_AT);

        assertThatThrownBy(() -> repository.saveAndFlush(second))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
