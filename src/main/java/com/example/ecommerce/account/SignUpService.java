package com.example.ecommerce.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class SignUpService {

    private static final Logger log = LoggerFactory.getLogger(SignUpService.class);

    private final PendingRegistrationRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final Duration pendingRegistrationTtl;

    public SignUpService(PendingRegistrationRepository repository, PasswordEncoder passwordEncoder, Clock clock,
            @Value("${app.auth.pending-registration-ttl}") Duration pendingRegistrationTtl) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.pendingRegistrationTtl = pendingRegistrationTtl;
    }

    /**
     * Stores a new pending registration (one sign-up attempt) with the normalised email and a bcrypt hash.
     * <p>
     * No account is created and no existing row is read or changed, so every valid request does the same work
     * whatever the address (no account enumeration). Earlier attempts for the same address keep their own hash.
     *
     * @throws IllegalArgumentException with a fixed message (never the input) if a rule in {@link AccountRules} fails
     */
    public void signUp(String email, String rawPassword) {
        // Validate before lower-casing: toLowerCase folds U+212A KELVIN SIGN into ASCII.
        String trimmed = email == null ? null : email.trim();
        if (!AccountRules.isAcceptableEmail(trimmed)) {
            throw new IllegalArgumentException("Email is invalid");
        }
        if (!AccountRules.isAcceptablePassword(rawPassword)) {
            throw new IllegalArgumentException("Password is invalid");
        }
        String normalized = AccountRules.normalizeEmail(trimmed);
        String hash = passwordEncoder.encode(rawPassword);
        Instant now = Instant.now(clock);
        PendingRegistration saved = repository.save(
                new PendingRegistration(normalized, hash, now, now.plus(pendingRegistrationTtl)));
        log.info("Pending registration {} stored", saved.getId());
    }
}
