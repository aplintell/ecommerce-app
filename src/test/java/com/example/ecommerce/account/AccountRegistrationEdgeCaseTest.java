package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.doReturn;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Clock;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class AccountRegistrationEdgeCaseTest {

    private static final String RAW_VALID = "Zq9#x123";
    private static final String RAW_72_ASCII = "a".repeat(72);
    private static final String RAW_SPACED = "  pass word  ";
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

    @Autowired
    private Clock clock;

    @Test
    void overLongPasswordShouldNotMatchAStored72ByteAccount() {
        String email = "long-" + UUID.randomUUID() + DOMAIN;
        accountService.register(email, RAW_72_ASCII);
        String hash = repository.findByEmail(email).orElseThrow().getPasswordHash();

        assertThat(passwordEncoder.matches(RAW_72_ASCII + "b", hash)).isFalse();
        assertThat(passwordEncoder.matches(RAW_72_ASCII, hash)).isTrue();
    }

    @Test
    void surroundingSpacesInThePasswordShouldBeKept() {
        String email = "spaced-" + UUID.randomUUID() + DOMAIN;
        accountService.register(email, RAW_SPACED);
        String hash = repository.findByEmail(email).orElseThrow().getPasswordHash();

        assertThat(passwordEncoder.matches(RAW_SPACED, hash)).isTrue();
        assertThat(passwordEncoder.matches("pass word", hash)).isFalse();
    }

    @Test
    void multibyte72BytePasswordShouldRoundTrip() {
        String email = "euro-" + UUID.randomUUID() + DOMAIN;
        String rawEuro = "€".repeat(24);
        accountService.register(email, rawEuro);
        String hash = repository.findByEmail(email).orElseThrow().getPasswordHash();

        assertThat(passwordEncoder.matches(rawEuro, hash)).isTrue();
    }

    @Test
    void invalidInputShouldNotBeEchoedInTheMessage() {
        String id = UUID.randomUUID().toString();
        String rejectedEmail = "josé-" + id + DOMAIN;

        assertThatThrownBy(() -> accountService.register(rejectedEmail, RAW_VALID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Email is invalid")
                .hasNoCause();
        Long count = jdbc.queryForObject(COUNT_BY_EMAIL, Long.class, rejectedEmail);
        assertThat(count).isZero();

        String rawShort = "Zq" + id.substring(0, 5);
        String shortEmail = "short-" + id + DOMAIN;
        assertThat(rawShort).hasSize(7);

        assertThatThrownBy(() -> accountService.register(shortEmail, rawShort))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Password is invalid")
                .hasNoCause();
    }

    @Test
    void email254ShouldPersistAndReadBack() {
        String id = UUID.randomUUID().toString();
        String email254 = "a".repeat(64) + "@" + id + "b".repeat(149) + ".com";
        assertThat(email254).hasSize(254);

        accountService.register(email254, RAW_VALID);

        assertThat(repository.findByEmail(email254))
                .isPresent()
                .get()
                .extracting(UserAccount::getEmail)
                .isEqualTo(email254);
    }

    @Test
    void uniqueKeyViolationThroughTheRealRepositoryShouldMapToDuplicate(CapturedOutput output) {
        String id = UUID.randomUUID().toString();
        String email = "race-" + id + DOMAIN;
        accountService.register(email, RAW_VALID);
        String hashBefore = repository.findByEmail(email).orElseThrow().getPasswordHash();

        UserAccountRepository racing = Mockito.mock(UserAccountRepository.class, AdditionalAnswers.delegatesTo(repository));
        doReturn(false).when(racing).existsByEmail(email);
        AccountService racingService = new AccountService(racing, passwordEncoder, clock);

        Throwable thrown = catchThrowable(() -> racingService.register(email, RAW_VALID));

        assertThat(thrown)
                .isInstanceOf(DuplicateEmailException.class)
                .hasMessage("Email already registered")
                .hasNoCause();
        assertThat(thrown.toString()).doesNotContain(email).doesNotContain(id);
        assertThat(stackTraceOf(thrown)).doesNotContain(email).doesNotContain(id);
        // Hibernate's SQL error logger must not write the database message (it contains the email) to the logs.
        assertThat(output.getAll()).doesNotContain(id);

        Long count = jdbc.queryForObject(COUNT_BY_EMAIL, Long.class, email);
        assertThat(count).isEqualTo(1L);
        assertThat(repository.findByEmail(email).orElseThrow().getPasswordHash()).isEqualTo(hashBefore);
    }

    private static String stackTraceOf(Throwable thrown) {
        StringWriter text = new StringWriter();
        thrown.printStackTrace(new PrintWriter(text));
        return text.toString();
    }
}
