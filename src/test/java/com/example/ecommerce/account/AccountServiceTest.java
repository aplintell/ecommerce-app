package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    private static final String EMAIL_254 = "a".repeat(64) + "@" + "b".repeat(185) + ".com";
    private static final String EMAIL_255 = "a".repeat(64) + "@" + "b".repeat(186) + ".com";
    private static final String VALID_EMAIL = "jane@example.com";

    private static final String RAW_VALID = "Zq9#x123";
    private static final String RAW_7_CHARS = "Zq9#x12";
    private static final String RAW_72_ASCII = "a".repeat(72);
    private static final String RAW_73_ASCII = "a".repeat(73);
    private static final String RAW_72_BYTES_MULTIBYTE = "€".repeat(24);
    private static final String RAW_60_CHARS_150_BYTES = "é€".repeat(30);
    private static final String RAW_WITH_SPACES = "  pass word  ";
    private static final String RAW_S3CRET = "s3cret-pass";

    private static final String STUB_HASH = "{bcrypt}stub";

    private static final String EMAIL_INVALID = "Email is invalid";
    private static final String INVALID_RAW_MESSAGE = "Password is invalid";
    private static final String DUPLICATE_MESSAGE = "Email already registered";

    private static final char KELVIN_SIGN = (char) 0x212A;
    private static final String KELVIN_EMAIL = KELVIN_SIGN + "ate@example.com";
    private static final String H2_EMAIL_KEY = "public.uk_user_account_email INDEX public.uk_user_account_email_INDEX_1";
    private static final String UNIQUE_VIOLATION_STATE = "23505";

    @Mock
    private UserAccountRepository repository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private AccountService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new AccountService(repository, passwordEncoder, clock);
    }

    private void stubAcceptedRegistration() {
        when(repository.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(any())).thenReturn(STUB_HASH);
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void registerShouldSaveNormalisedEmailEncodedHashAndClockTime() {
        stubAcceptedRegistration();

        UserAccount account = service.register("  Jane.Doe@Example.COM ", RAW_S3CRET);

        assertThat(account.getEmail()).isEqualTo("jane.doe@example.com");
        assertThat(account.getPasswordHash()).isEqualTo(STUB_HASH);
        assertThat(account.getCreatedAt()).isEqualTo(NOW);
        verify(repository).existsByEmail("jane.doe@example.com");
        verify(passwordEncoder).encode(RAW_S3CRET);
    }

    @Test
    void registerShouldPassThePasswordUntrimmedToTheEncoder() {
        stubAcceptedRegistration();

        service.register(VALID_EMAIL, RAW_WITH_SPACES);

        verify(passwordEncoder).encode(RAW_WITH_SPACES);
    }

    @Test
    void registerShouldThrowDuplicateWhenTheEmailExists() {
        when(repository.existsByEmail(anyString())).thenReturn(true);

        assertThatThrownBy(() -> service.register(VALID_EMAIL, RAW_VALID))
                .isInstanceOf(DuplicateEmailException.class)
                .hasMessage(DUPLICATE_MESSAGE)
                .hasNoCause();

        verifyNoInteractions(passwordEncoder);
        verify(repository, never()).saveAndFlush(any());
    }

    private void stubSaveFailure(DataIntegrityViolationException failure) {
        when(repository.existsByEmail(anyString())).thenReturn(false);
        when(passwordEncoder.encode(any())).thenReturn(STUB_HASH);
        when(repository.saveAndFlush(any())).thenThrow(failure);
    }

    private static DataIntegrityViolationException violationOf(String constraintName) {
        SQLException sql = new SQLException("violation for " + VALID_EMAIL, UNIQUE_VIOLATION_STATE);
        return new DataIntegrityViolationException("could not execute statement for " + VALID_EMAIL,
                new ConstraintViolationException("violation for " + VALID_EMAIL, sql, constraintName));
    }

    @Test
    void registerShouldMapAUniqueKeyViolationToDuplicate() {
        stubSaveFailure(violationOf(H2_EMAIL_KEY));

        assertThatThrownBy(() -> service.register(VALID_EMAIL, RAW_VALID))
                .isInstanceOf(DuplicateEmailException.class)
                .hasMessage(DUPLICATE_MESSAGE)
                .hasNoCause();
    }

    @Test
    void registerShouldMapTheEmailKeyViolationIgnoringCase() {
        stubSaveFailure(violationOf("PUBLIC.UK_USER_ACCOUNT_EMAIL"));

        assertThatThrownBy(() -> service.register(VALID_EMAIL, RAW_VALID))
                .isInstanceOf(DuplicateEmailException.class)
                .hasMessage(DUPLICATE_MESSAGE)
                .hasNoCause();
    }

    @Test
    void registerShouldNotMapAnotherConstraintViolationToDuplicate() {
        stubSaveFailure(violationOf("ck_other"));

        assertThatThrownBy(() -> service.register(VALID_EMAIL, RAW_VALID))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("Could not store the account (constraint: ck_other)")
                .hasNoCause()
                .message().doesNotContain(VALID_EMAIL);
    }

    @Test
    void registerShouldReportAnUnknownConstraintWhenNoConstraintViolationIsInTheChain() {
        SQLException sql = new SQLException("value too long for " + VALID_EMAIL, "22001");
        stubSaveFailure(new DataIntegrityViolationException("could not execute statement for " + VALID_EMAIL, sql));

        assertThatThrownBy(() -> service.register(VALID_EMAIL, RAW_VALID))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("Could not store the account (constraint: unknown)")
                .hasNoCause()
                .message().doesNotContain(VALID_EMAIL);
    }

    @Test
    void registerShouldRejectAKelvinSignBeforeLowerCasingTheEmail() {
        assertThatThrownBy(() -> service.register(KELVIN_EMAIL, RAW_VALID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(EMAIL_INVALID);

        verifyNoInteractions(repository, passwordEncoder);
    }

    static Stream<String> invalidEmails() {
        return Stream.of("   ", EMAIL_255, "jane doe@example.com", "josé@example.com");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @MethodSource("invalidEmails")
    void registerShouldRejectInvalidEmails(String email) {
        assertThatThrownBy(() -> service.register(email, RAW_VALID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(EMAIL_INVALID);

        verifyNoInteractions(repository, passwordEncoder);
    }

    static Stream<String> invalidRawValues() {
        return Stream.of(RAW_7_CHARS, RAW_73_ASCII, RAW_60_CHARS_150_BYTES);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @MethodSource("invalidRawValues")
    void registerShouldRejectInvalidPasswords(String raw) {
        assertThatThrownBy(() -> service.register(VALID_EMAIL, raw))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(INVALID_RAW_MESSAGE);

        verifyNoInteractions(repository, passwordEncoder);
    }

    static Stream<String> boundaryRawValues() {
        return Stream.of(RAW_VALID, RAW_72_ASCII, RAW_72_BYTES_MULTIBYTE);
    }

    @ParameterizedTest
    @MethodSource("boundaryRawValues")
    void registerShouldAcceptBoundaryPasswords(String raw) {
        stubAcceptedRegistration();

        UserAccount account = service.register(VALID_EMAIL, raw);

        assertThat(account).isNotNull();
        verify(passwordEncoder).encode(raw);
    }

    @Test
    void registerShouldAcceptA254CharacterEmail() {
        stubAcceptedRegistration();

        UserAccount account = service.register(EMAIL_254, RAW_VALID);

        assertThat(account.getEmail()).isEqualTo(EMAIL_254).hasSize(254);
    }

    @Test
    void registerShouldCheckTheEmailBeforeThePassword() {
        assertThatThrownBy(() -> service.register("josé@example.com", "short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(EMAIL_INVALID);

        verifyNoInteractions(repository, passwordEncoder);
    }
}
