package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class ConfirmAccountServiceTest {

    private static final String RAW_TOKEN = "A".repeat(42) + "_";
    private static final String TOKEN_HASH = TokenCodec.sha256Hex(RAW_TOKEN);
    private static final String MALFORMED_TOKEN = "abc";
    private static final String EMAIL = "confirm-service@example.com";
    private static final long ATTEMPT_ID = 7L;

    @Mock
    private ConfirmationStore store;

    @Mock
    private PendingRegistrationCleanup cleanup;

    private ConfirmAccountService service;

    @BeforeEach
    void setUp() {
        service = new ConfirmAccountService(store, cleanup);
    }

    private static ConfirmationResult created() {
        return new ConfirmationResult(ATTEMPT_ID, EMAIL, true);
    }

    @Test
    void previewShouldNotTouchTheStoreForAMalformedToken() {
        Optional<PendingConfirmation> preview = service.preview(MALFORMED_TOKEN);

        assertThat(preview).isEmpty();
        verifyNoInteractions(store, cleanup);
    }

    @Test
    void confirmShouldNotTouchTheStoreForAMalformedToken() {
        boolean confirmed = service.confirm(MALFORMED_TOKEN);

        assertThat(confirmed).isFalse();
        verifyNoInteractions(store, cleanup);
    }

    @Test
    void confirmShouldBeFalseWhenTheClaimIsEmpty() {
        // No stub (Gotchas "Strict stubs and RED"): the mock already returns Optional.empty().
        boolean confirmed = service.confirm(RAW_TOKEN);

        verify(store).claimAndCreateAccount(TOKEN_HASH);
        verifyNoInteractions(cleanup);
        assertThat(confirmed).isFalse();
    }

    @Test
    void confirmShouldCleanUpAfterTheClaim() {
        when(store.claimAndCreateAccount(TOKEN_HASH)).thenReturn(Optional.of(created()));

        boolean confirmed = service.confirm(RAW_TOKEN);

        assertThat(confirmed).isTrue();
        InOrder order = inOrder(store, cleanup);
        order.verify(store).claimAndCreateAccount(TOKEN_HASH);
        order.verify(cleanup).cleanUpAttemptsOf(EMAIL);
    }

    @Test
    void confirmShouldRetryOnceAfterALockFailure() {
        when(store.claimAndCreateAccount(TOKEN_HASH))
                .thenThrow(new CannotAcquireLockException("lock"))
                .thenReturn(Optional.of(created()));

        boolean confirmed = service.confirm(RAW_TOKEN);

        assertThat(confirmed).as("the second claim succeeded").isTrue();
        verify(store, times(2)).claimAndCreateAccount(TOKEN_HASH);
    }

    @Test
    void confirmShouldPropagateASecondLockFailure() {
        CannotAcquireLockException second = new CannotAcquireLockException("second lock");
        when(store.claimAndCreateAccount(TOKEN_HASH))
                .thenThrow(new CannotAcquireLockException("first lock"))
                .thenThrow(second);

        assertThatThrownBy(() -> service.confirm(RAW_TOKEN)).isSameAs(second);

        verify(store, times(2)).claimAndCreateAccount(TOKEN_HASH);
        verifyNoInteractions(cleanup);
    }

    @Test
    void confirmShouldSucceedWhenCleanupFails(CapturedOutput output) {
        when(store.claimAndCreateAccount(TOKEN_HASH)).thenReturn(Optional.of(created()));
        when(cleanup.cleanUpAttemptsOf(EMAIL)).thenThrow(new DataAccessResourceFailureException("cleanup down"));

        boolean confirmed = service.confirm(RAW_TOKEN);

        assertThat(confirmed).as("cleanup is best effort").isTrue();
        assertThat(output.getAll())
                .contains("Cleanup after confirming attempt " + ATTEMPT_ID + " failed")
                .as("AC16: no email in the log")
                .doesNotContain(EMAIL);
    }
}
