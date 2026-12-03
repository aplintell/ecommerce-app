package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

/** AC16: the confirmation records never print the email or the password hash. */
class ConfirmationRecordsTest {

    private static final String EMAIL = "records@example.com";
    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuv";

    @Test
    void pendingConfirmationToStringShouldOmitTheEmail() {
        String text = new PendingConfirmation(EMAIL, Instant.parse("2026-12-03T10:02:30Z")).toString();

        assertThat(text).contains("2026-12-03T10:02:30Z").doesNotContain(EMAIL);
    }

    @Test
    void confirmationResultToStringShouldOmitTheEmail() {
        String text = new ConfirmationResult(7L, EMAIL, true).toString();

        assertThat(text).contains("attemptId=7").doesNotContain(EMAIL);
    }

    @Test
    void attemptToStringShouldOmitTheEmailAndHash() {
        String text = new ConfirmationStore.Attempt(7L, EMAIL, HASH).toString();

        assertThat(text).contains("id=7").doesNotContain(EMAIL).doesNotContain(HASH);
    }
}
