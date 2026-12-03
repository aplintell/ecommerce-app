package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/** Repository round trip, query order and toString of {@link PendingRegistration} (AC1, AC11). */
@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class PendingRegistrationRepositoryTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-02T10:00:00.123456Z");
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-09T10:00:00.123456Z");

    @Autowired
    private PendingRegistrationRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void savedAttemptShouldRoundTrip() {
        String email = "repo-" + UUID.randomUUID() + "@example.com";
        PendingRegistration saved = repository.saveAndFlush(
                new PendingRegistration(email, "{bcrypt}stub-hash", CREATED_AT, EXPIRES_AT));
        entityManager.clear();

        PendingRegistration found = repository.findById(saved.getId()).orElseThrow();

        assertThat(found.getEmail()).isEqualTo(email);
        assertThat(found.getPasswordHash()).isEqualTo("{bcrypt}stub-hash");
        assertThat(found.getCreatedAt()).isEqualTo(CREATED_AT);
        assertThat(found.getExpiresAt()).isEqualTo(EXPIRES_AT);
    }

    @Test
    void findByEmailShouldReturnOnlyThatEmailOldestFirst() {
        String uuid = UUID.randomUUID().toString();
        String emailA = "a-" + uuid + "@example.com";
        String emailB = "b-" + uuid + "@example.com";
        repository.save(new PendingRegistration(emailA, "hash-1", CREATED_AT, EXPIRES_AT));
        repository.save(new PendingRegistration(emailB, "hash-other", CREATED_AT, EXPIRES_AT));
        repository.save(new PendingRegistration(emailA, "hash-2", CREATED_AT, EXPIRES_AT));
        repository.flush();
        entityManager.clear();

        List<PendingRegistration> found = repository.findByEmailOrderByIdAsc(emailA);

        assertThat(found).hasSize(2);
        assertThat(found.get(0).getId()).isLessThan(found.get(1).getId());
        assertThat(found).extracting(PendingRegistration::getPasswordHash).containsExactly("hash-1", "hash-2");
        assertThat(found).extracting(PendingRegistration::getEmail).containsOnly(emailA);
    }

    @Test
    void toStringShouldNotContainTheEmailOrHash() {
        String email = "str-" + UUID.randomUUID() + "@example.com";
        String hash = "{bcrypt}hash-" + UUID.randomUUID();
        PendingRegistration saved = repository.saveAndFlush(
                new PendingRegistration(email, hash, CREATED_AT, EXPIRES_AT));

        String text = saved.toString();

        assertThat(text).isEqualTo("PendingRegistration[id=" + saved.getId() + "]")
                .doesNotContain(email)
                .doesNotContain(hash);
    }
}
