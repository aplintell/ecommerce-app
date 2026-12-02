package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class SignUpIntegrationTest {

    private static final String RAW_FIRST = "Zq9#x123";
    private static final String RAW_OTHER = "Other#9876";

    @Autowired
    private SignUpService signUpService;

    @Autowired
    private PendingRegistrationRepository repository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void repeatSignUpShouldStoreASecondAttemptAndNeverChangeTheFirst() {
        String uuid = UUID.randomUUID().toString();
        String email = "rep-" + uuid + "@example.com";

        signUpService.signUp(email, RAW_FIRST);
        List<PendingRegistration> afterFirst = repository.findByEmailOrderByIdAsc(email);
        assertThat(afterFirst).as("rows after the first attempt").hasSize(1);
        String firstHash = afterFirst.get(0).getPasswordHash();

        signUpService.signUp("REP-" + uuid + "@EXAMPLE.COM", RAW_OTHER);
        List<PendingRegistration> rows = repository.findByEmailOrderByIdAsc(email);
        assertThat(rows).as("rows after the repeat attempt").hasSize(2);

        PendingRegistration first = rows.get(0);
        PendingRegistration second = rows.get(1);
        assertThat(first.getPasswordHash()).isEqualTo(firstHash);
        assertThat(passwordEncoder.matches(RAW_FIRST, first.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches(RAW_OTHER, first.getPasswordHash())).isFalse();
        assertThat(passwordEncoder.matches(RAW_OTHER, second.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches(RAW_FIRST, second.getPasswordHash())).isFalse();
    }

    @Test
    void storedAttemptShouldExpireSevenDaysAfterCreation() {
        String email = "ttl-" + UUID.randomUUID() + "@example.com";

        signUpService.signUp(email, RAW_FIRST);

        List<PendingRegistration> rows = repository.findByEmailOrderByIdAsc(email);
        assertThat(rows).hasSize(1);
        PendingRegistration row = rows.get(0);
        assertThat(Duration.between(row.getCreatedAt(), row.getExpiresAt())).isEqualTo(Duration.ofDays(7));
    }

    @Test
    void storedHashShouldMatchOnlyTheExactPassword() {
        String longEmail = "len-" + UUID.randomUUID() + "@example.com";
        String spacedEmail = "spc-" + UUID.randomUUID() + "@example.com";
        String raw72 = "a".repeat(72);
        String rawSpaced = "  pass word  ";

        signUpService.signUp(longEmail, raw72);
        List<PendingRegistration> longRows = repository.findByEmailOrderByIdAsc(longEmail);
        assertThat(longRows).hasSize(1);
        assertThat(passwordEncoder.matches(raw72 + "b", longRows.get(0).getPasswordHash())).isFalse();

        signUpService.signUp(spacedEmail, rawSpaced);
        List<PendingRegistration> spacedRows = repository.findByEmailOrderByIdAsc(spacedEmail);
        assertThat(spacedRows).hasSize(1);
        String spacedHash = spacedRows.get(0).getPasswordHash();
        assertThat(passwordEncoder.matches("pass word", spacedHash)).isFalse();
        assertThat(passwordEncoder.matches(rawSpaced, spacedHash)).isTrue();
    }

    @Test
    void signUpShouldLogNeitherTheEmailNorThePassword(CapturedOutput output) {
        String uuid = UUID.randomUUID().toString();
        String email = "log-" + uuid + "@example.com";
        String raw = "Lg9#" + uuid.substring(0, 8);

        signUpService.signUp(email, raw);

        assertThat(repository.findByEmailOrderByIdAsc(email)).hasSize(1);
        assertThat(output.getAll()).doesNotContain(uuid).doesNotContain(raw);
    }
}
