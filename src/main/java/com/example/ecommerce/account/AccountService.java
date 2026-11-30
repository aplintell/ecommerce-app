package com.example.ecommerce.account;

import java.time.Clock;
import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Creates shopper accounts. Emails are normalised before the uniqueness check and before saving;
 * passwords are hashed through the {@link PasswordEncoder} bean. Callers must validate the password
 * length first (at most {@link UserAccount#MAX_PASSWORD_BYTES} UTF-8 bytes).
 */
@Service
public class AccountService {

    private final UserAccountRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AccountService(UserAccountRepository repository, PasswordEncoder passwordEncoder, Clock clock) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /**
     * Registers a new account.
     *
     * @throws DuplicateEmailException if an account with the normalised email already exists,
     *                                 including a concurrent sign-up that hits the unique constraint
     */
    public UserAccount register(String email, String rawPassword) {
        String normalized = UserAccount.normalizeEmail(email);
        if (repository.existsByEmail(normalized)) {
            throw new DuplicateEmailException();
        }
        try {
            return repository.saveAndFlush(
                    new UserAccount(normalized, passwordEncoder.encode(rawPassword), Instant.now(clock)));
        } catch (DataIntegrityViolationException e) {
            // Only uk_user_account_email can be violated by user input (see PRP Contracts).
            throw new DuplicateEmailException();
        }
    }

    /** Thrown when the email is already registered. The message never contains the email. */
    public static class DuplicateEmailException extends RuntimeException {

        public DuplicateEmailException() {
            super("Email already registered");
        }
    }
}
