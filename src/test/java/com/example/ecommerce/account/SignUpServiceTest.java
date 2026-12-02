package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class SignUpServiceTest {

    private static final String RAW_VALID = "Zq9#x123";
    private static final String HASH = "{bcrypt}stub";
    private static final String VALID_EMAIL = "jane@example.com";

    @Mock
    private PendingRegistrationRepository repository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private SignUpService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC);
        service = new SignUpService(repository, passwordEncoder, clock, Duration.ofDays(7));
    }

    static Stream<String> invalidPasswords() {
        return Stream.of("", "Zq9#x12", "a".repeat(73), "€".repeat(25));
    }

    @Test
    void signUpShouldStoreANewAttemptWithTheNormalisedEmailHashAndTimes() {
        when(passwordEncoder.encode(RAW_VALID)).thenReturn(HASH);
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.signUp("  Jane.Doe@Example.COM ", RAW_VALID);

        ArgumentCaptor<PendingRegistration> captor = ArgumentCaptor.forClass(PendingRegistration.class);
        verify(repository).save(captor.capture());
        PendingRegistration saved = captor.getValue();
        assertThat(saved.getEmail()).isEqualTo("jane.doe@example.com");
        assertThat(saved.getPasswordHash()).isEqualTo(HASH);
        assertThat(saved.getCreatedAt()).isEqualTo(Instant.parse("2026-12-02T10:00:00Z"));
        assertThat(saved.getExpiresAt()).isEqualTo(Instant.parse("2026-12-09T10:00:00Z"));
    }

    @Test
    void signUpShouldHashOnceAndOnlyInsert() {
        when(passwordEncoder.encode(RAW_VALID)).thenReturn(HASH);
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.signUp(VALID_EMAIL, RAW_VALID);

        verify(passwordEncoder).encode(RAW_VALID);
        verify(repository).save(any());
        verifyNoMoreInteractions(repository, passwordEncoder);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "jane doe@example.com", "josé@example.com"})
    void signUpShouldRejectAnUnacceptableEmail(String email) {
        assertThatThrownBy(() -> service.signUp(email, RAW_VALID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Email is invalid")
                .hasNoCause();

        verifyNoInteractions(repository, passwordEncoder);
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("invalidPasswords")
    void signUpShouldRejectAnUnacceptablePassword(String rawValue) {
        assertThatThrownBy(() -> service.signUp(VALID_EMAIL, rawValue))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Password is invalid")
                .hasNoCause();

        verifyNoInteractions(repository, passwordEncoder);
    }
}
