package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Mapping, lookup and toString of {@link UserAccount} (AC2), and that a duplicate written through JPA
 * does not put the email into the log (AC3). Not {@code @DataJpaTest}: {@code saveAndFlush} must commit.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class UserAccountRepositoryTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-03T10:00:00.123456Z");

    @Autowired
    private UserAccountRepository repository;

    @Test
    void savedAccountShouldBeFoundByEmail() {
        String email = "acct-" + UUID.randomUUID() + "@example.com";
        String hash = "{bcrypt}hash-" + UUID.randomUUID();
        repository.saveAndFlush(new UserAccount(email, hash, CREATED_AT));

        UserAccount found = repository.findByEmail(email).orElseThrow();

        assertThat(found.getId()).isNotNull();
        assertThat(found.getEmail()).isEqualTo(email);
        assertThat(found.getPasswordHash()).isEqualTo(hash);
        assertThat(found.getCreatedAt()).isEqualTo(CREATED_AT);
    }

    @Test
    void unknownEmailShouldGiveEmpty() {
        String email = "unknown-" + UUID.randomUUID() + "@example.com";

        assertThat(repository.findByEmail(email)).isEmpty();
    }

    @Test
    void toStringShouldHideEmailAndHash() {
        String email = "str-" + UUID.randomUUID() + "@example.com";
        String hash = "{bcrypt}hash-" + UUID.randomUUID();
        UserAccount saved = repository.saveAndFlush(new UserAccount(email, hash, CREATED_AT));

        String text = saved.toString();

        assertThat(text).isEqualTo("UserAccount[id=" + saved.getId() + "]")
                .doesNotContain(email)
                .doesNotContain(hash);
    }

    @Test
    void duplicateThroughJpaShouldNotLogTheEmail(CapturedOutput output) {
        String uuid = UUID.randomUUID().toString();
        String email = "dup-" + uuid + "@example.com";
        repository.saveAndFlush(new UserAccount(email, "hash-1", CREATED_AT));

        assertThatThrownBy(() -> repository.saveAndFlush(new UserAccount(email, "hash-2", CREATED_AT)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(output.getAll())
                .as("a duplicate user_account must not put the email into the log (A4)")
                .doesNotContain(uuid);
    }
}
