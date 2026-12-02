package com.example.ecommerce.account;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

import org.hibernate.exception.ConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AccountService {

    private static final String EMAIL_UNIQUE_KEY = "uk_user_account_email";
    private static final int MAX_CAUSE_DEPTH = 16;

    private final UserAccountRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AccountService(UserAccountRepository repository, PasswordEncoder passwordEncoder, Clock clock) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /**
     * Registers a new account: normalises and validates the email, validates the password and stores it only as a
     * bcrypt hash.
     * <p>
     * Not transactional, so that the unique-key violation of a concurrent duplicate can be mapped.
     *
     * @throws IllegalArgumentException if the email or the password is invalid
     * @throws DuplicateEmailException if an account already exists for the normalised email
     * @throws IllegalStateException if storing fails on a constraint other than the email unique key (no cause chained)
     */
    public UserAccount register(String email, String rawPassword) {
        // Validate before lower-casing: toLowerCase folds non-ASCII such as U+212A KELVIN SIGN into ASCII.
        String trimmed = email == null ? null : email.trim();
        if (!UserAccount.isAcceptableEmail(trimmed)) {
            throw new IllegalArgumentException("Email is invalid");
        }
        String normalized = UserAccount.normalizeEmail(email);
        if (!UserAccount.isAcceptablePassword(rawPassword)) {
            throw new IllegalArgumentException("Password is invalid");
        }
        if (repository.existsByEmail(normalized)) {
            throw new DuplicateEmailException();
        }
        UserAccount account = new UserAccount(normalized, passwordEncoder.encode(rawPassword), Instant.now(clock));
        try {
            return repository.saveAndFlush(account);
        } catch (DataIntegrityViolationException e) {
            // Causes intentionally not chained: their SQL messages contain the email.
            String constraint = violatedConstraint(e);
            if (constraint != null && constraint.toLowerCase(Locale.ROOT).contains(EMAIL_UNIQUE_KEY)) {
                // Concurrent duplicate: the unique key uk_user_account_email rejected the second insert.
                throw new DuplicateEmailException();
            }
            throw new IllegalStateException("Could not store the account (constraint: "
                    + (constraint != null ? constraint : "unknown") + ")");
        }
    }

    /**
     * Returns the constraint name of the first Hibernate constraint violation in the (bounded) cause chain, or null.
     */
    private static String violatedConstraint(Throwable failure) {
        return Stream.iterate(failure, Objects::nonNull, Throwable::getCause)
                .limit(MAX_CAUSE_DEPTH)
                .filter(ConstraintViolationException.class::isInstance)
                .map(ConstraintViolationException.class::cast)
                .findFirst()
                .map(ConstraintViolationException::getConstraintName)
                .orElse(null);
    }
}
