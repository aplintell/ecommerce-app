package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

class UserAccountTest {

    private static final char KELVIN_SIGN = (char) 0x212A;

    private static final String EMAIL_254 = "a".repeat(64) + "@" + "b".repeat(185) + ".com";
    private static final String EMAIL_255 = "a".repeat(64) + "@" + "b".repeat(186) + ".com";

    private static final String RAW_8_CHARS = "Zq9#x123";
    private static final String RAW_7_CHARS = "Zq9#x12";
    private static final String RAW_72_ASCII = "a".repeat(72);
    private static final String RAW_73_ASCII = "a".repeat(73);
    private static final String RAW_72_BYTES_MULTIBYTE = "€".repeat(24);
    private static final String RAW_75_BYTES_MULTIBYTE = "€".repeat(25);
    private static final String RAW_60_CHARS_150_BYTES = "é€".repeat(30);
    private static final String RAW_WITH_SPACES = "  pass word  ";

    @Test
    void normalizeEmailShouldReturnNullForNull() {
        assertThat(UserAccount.normalizeEmail(null)).isNull();
    }

    @Test
    void normalizeEmailShouldTrimAndLowerCaseWithRootLocale() {
        assertThat(UserAccount.normalizeEmail("  Jane.Doe@Example.COM \t")).isEqualTo("jane.doe@example.com");
        assertThat(UserAccount.normalizeEmail("already@lower.com")).isEqualTo("already@lower.com");
    }

    @Test
    void normalizeEmailShouldFoldTheKelvinSignToAsciiSoValidationMustRunBeforeIt() {
        assertThat(UserAccount.normalizeEmail(" " + KELVIN_SIGN + "ate@example.com ")).isEqualTo("kate@example.com");
    }

    @Test
    void passwordTooLongShouldBeFalseForNull() {
        assertThat(UserAccount.passwordTooLong(null)).isFalse();
    }

    static Stream<String> upTo72Bytes() {
        return Stream.of("", RAW_72_ASCII, RAW_72_BYTES_MULTIBYTE);
    }

    @ParameterizedTest
    @MethodSource("upTo72Bytes")
    void passwordTooLongShouldBeFalseUpTo72Bytes(String raw) {
        assertThat(UserAccount.passwordTooLong(raw)).isFalse();
    }

    static Stream<String> above72Bytes() {
        return Stream.of(RAW_73_ASCII, RAW_75_BYTES_MULTIBYTE, RAW_60_CHARS_150_BYTES);
    }

    @ParameterizedTest
    @MethodSource("above72Bytes")
    void passwordTooLongShouldBeTrueAbove72Bytes(String raw) {
        assertThat(UserAccount.passwordTooLong(raw)).isTrue();
    }

    @Test
    void emailFixturesShouldHaveTheIntendedLengths() {
        assertThat(EMAIL_254).hasSize(254);
        assertThat(EMAIL_255).hasSize(255);
    }

    static Stream<String> acceptableEmails() {
        return Stream.of("a@b", "jane.doe@example.com", "!#$%&'*+/=?^_`{|}~@example.com", EMAIL_254);
    }

    @ParameterizedTest
    @MethodSource("acceptableEmails")
    void isAcceptableEmailShouldAcceptPrintableAsciiUpTo254(String normalized) {
        assertThat(UserAccount.isAcceptableEmail(normalized)).isTrue();
    }

    static Stream<String> unacceptableEmails() {
        return Stream.of(EMAIL_255, "jane doe@example.com", "josé@example.com", "tab\t@example.com",
                "del\u007F@example.com", " lead@example.com", KELVIN_SIGN + "ate@example.com");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @MethodSource("unacceptableEmails")
    void isAcceptableEmailShouldReject(String normalized) {
        assertThat(UserAccount.isAcceptableEmail(normalized)).isFalse();
    }

    static Stream<String> acceptablePasswords() {
        return Stream.of(RAW_8_CHARS, RAW_72_ASCII, RAW_72_BYTES_MULTIBYTE, RAW_WITH_SPACES);
    }

    @ParameterizedTest
    @MethodSource("acceptablePasswords")
    void isAcceptablePasswordShouldAccept(String raw) {
        assertThat(UserAccount.isAcceptablePassword(raw)).isTrue();
    }

    static Stream<String> unacceptablePasswords() {
        return Stream.of(RAW_7_CHARS, RAW_73_ASCII, RAW_75_BYTES_MULTIBYTE, RAW_60_CHARS_150_BYTES);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @MethodSource("unacceptablePasswords")
    void isAcceptablePasswordShouldReject(String raw) {
        assertThat(UserAccount.isAcceptablePassword(raw)).isFalse();
    }

    @Test
    void constructorShouldExposeValuesThroughGetters() {
        Instant createdAt = Instant.parse("2026-12-02T10:00:00Z");

        UserAccount account = new UserAccount("a@b.c", "{bcrypt}x", createdAt);

        assertThat(account.getEmail()).isEqualTo("a@b.c");
        assertThat(account.getPasswordHash()).isEqualTo("{bcrypt}x");
        assertThat(account.getCreatedAt()).isEqualTo(createdAt);
        assertThat(account.getId()).isNull();
    }
}
