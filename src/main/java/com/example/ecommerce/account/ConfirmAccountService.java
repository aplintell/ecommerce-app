package com.example.ecommerce.account;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Confirms a token. Deliberately not transactional: the claim and the cleanup each run in their own transaction
 * (auth-02 A2), and a lock failure is retried once from outside the failed transaction.
 */
@Service
public class ConfirmAccountService {

    private static final Logger log = LoggerFactory.getLogger(ConfirmAccountService.class);

    private final ConfirmationStore store;
    private final PendingRegistrationCleanup cleanup;

    public ConfirmAccountService(ConfirmationStore store, PendingRegistrationCleanup cleanup) {
        this.store = store;
        this.cleanup = cleanup;
    }

    /** The address and attempt time for a usable token; empty for anything else. Changes nothing. */
    public Optional<PendingConfirmation> preview(String rawToken) {
        if (!TokenCodec.isWellFormed(rawToken)) {
            return Optional.empty();
        }
        return store.findPending(TokenCodec.sha256Hex(rawToken));
    }

    /**
     * True if the token was usable: the account was created, or already existed and was left unchanged.
     *
     * @throws PessimisticLockingFailureException if the claim hits a lock failure twice
     */
    public boolean confirm(String rawToken) {
        if (!TokenCodec.isWellFormed(rawToken)) {
            return false;
        }
        Optional<ConfirmationResult> result = claimWithOneRetry(TokenCodec.sha256Hex(rawToken));
        result.ifPresent(this::cleanUp);
        return result.isPresent();
    }

    private Optional<ConfirmationResult> claimWithOneRetry(String tokenHash) {
        try {
            return store.claimAndCreateAccount(tokenHash);
        } catch (PessimisticLockingFailureException firstFailure) {
            log.info("Confirmation hit a lock failure; retrying once");
            return store.claimAndCreateAccount(tokenHash);
        }
    }

    /** Best effort (roadmap A6): a failure is logged by attempt id only and never changes the response. */
    private void cleanUp(ConfirmationResult result) {
        try {
            int removed = cleanup.cleanUpAttemptsOf(result.email());
            log.info("Attempt {} confirmed ({}); {} pending attempts removed", result.attemptId(),
                    result.created() ? "account created" : "account already existed", removed);
        } catch (RuntimeException e) {
            log.warn("Cleanup after confirming attempt {} failed; the purge removes the rows", result.attemptId());
        }
    }
}
