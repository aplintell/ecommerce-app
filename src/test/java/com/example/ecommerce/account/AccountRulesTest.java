package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AccountRulesTest {

    // 64 + 1 + 63 + 1 + 63 + 1 + 57 + 4 = 254 characters; valid for @Email (local part <= 64, labels <= 63)
    private static final String EMAIL_254 =
            "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(57) + ".com";
    // 255 characters, also valid for @Email, so only the length rule fails
    private static final String EMAIL_255 =
            "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com";

    private static final String RAW_VALID = "Zq9#x123";

    @Test
    void normalizeEmailShouldTrimAndLowerCase() {
        // Given a padded mixed-case email and a null
        // When normalised
        // Then it is trimmed and lower-cased, and null stays null
        assertThat(AccountRules.normalizeEmail("  Jane.Doe@Example.COM ")).isEqualTo("jane.doe@example.com");
        assertThat(AccountRules.normalizeEmail(null)).isNull();
    }

    @Test
    void acceptableEmailShouldAllowPrintableAsciiUpTo254Characters() {
        // Given the 254 and 255 character constants
        assertThat(EMAIL_254).hasSize(254);
        assertThat(EMAIL_255).hasSize(255);
        // When checked, then ordinary and maximum-length addresses are accepted
        assertThat(AccountRules.isAcceptableEmail("jane@example.com")).isTrue();
        assertThat(AccountRules.isAcceptableEmail(EMAIL_254)).isTrue();
    }

    @Test
    void acceptableEmailShouldRejectEmptyTooLongSpacesAndNonAscii() {
        // Given unacceptable values, when checked, then all are rejected
        assertThat(AccountRules.isAcceptableEmail(null)).as("null").isFalse();
        assertThat(AccountRules.isAcceptableEmail("")).as("empty").isFalse();
        assertThat(AccountRules.isAcceptableEmail(EMAIL_255)).as("255 characters").isFalse();
        assertThat(AccountRules.isAcceptableEmail("jane doe@example.com")).as("space").isFalse();
        assertThat(AccountRules.isAcceptableEmail("josé@example.com")).as("non-ASCII").isFalse();
        assertThat(AccountRules.isAcceptableEmail("Kelvin@example.com")).as("kelvin sign").isFalse();
    }

    @Test
    void acceptablePasswordShouldCountCharactersForTheMinimumAndBytesForTheMaximum() {
        // Given values around the 8 character minimum and the 72 byte maximum
        // When checked, then the unacceptable ones are rejected
        assertThat(AccountRules.isAcceptablePassword(null)).as("null").isFalse();
        assertThat(AccountRules.isAcceptablePassword("Zq9#x12")).as("7 characters").isFalse();
        assertThat(AccountRules.isAcceptablePassword("a".repeat(73))).as("73 bytes").isFalse();
        assertThat(AccountRules.isAcceptablePassword("€".repeat(25))).as("75 bytes").isFalse();
        // And the acceptable ones are accepted
        assertThat(AccountRules.isAcceptablePassword(RAW_VALID)).as("valid").isTrue();
        assertThat(AccountRules.isAcceptablePassword("a".repeat(72))).as("72 bytes").isTrue();
        assertThat(AccountRules.isAcceptablePassword("€".repeat(24))).as("72 bytes in 24 characters").isTrue();
        assertThat(AccountRules.isAcceptablePassword(" ".repeat(8))).as("spaces are not trimmed").isTrue();
    }

    @Test
    void passwordTooLongShouldCountUtf8Bytes() {
        // Given values at and over the 72 byte limit
        // When checked, then only more than 72 UTF-8 bytes is too long
        assertThat(AccountRules.passwordTooLong("a".repeat(72))).as("72 bytes").isFalse();
        assertThat(AccountRules.passwordTooLong("a".repeat(73))).as("73 bytes").isTrue();
        assertThat(AccountRules.passwordTooLong("€".repeat(24))).as("72 bytes in 24 characters").isFalse();
        assertThat(AccountRules.passwordTooLong("€".repeat(25))).as("75 bytes").isTrue();
        assertThat(AccountRules.passwordTooLong(null)).as("null").isFalse();
    }
}
