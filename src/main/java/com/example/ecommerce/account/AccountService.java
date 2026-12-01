package com.example.ecommerce.account;

import java.time.Clock;
import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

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
     * Registers a new account: normalises and validates the email, validates the password and stores it only as a
     * bcrypt hash.
     * <p>
     * Not transactional, so that the unique-key violation of a concurrent duplicate can be mapped.
     *
     * @throws IllegalArgumentException if the email or the password is invalid
     * @throws DuplicateEmailException if an account already exists for the normalised email
     */
    public UserAccount register(String email, String rawPassword) {
        String normalized = UserAccount.normalizeEmail(email);
        if (!UserAccount.isAcceptableEmail(normalized)) {
            throw new IllegalArgumentException("Email is invalid");
        }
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
            // Concurrent duplicate: the unique key uk_user_account_email rejected the second insert.
            // Cause intentionally not chained: its SQL message contains the email.
            throw new DuplicateEmailException();
        }
    }
}
