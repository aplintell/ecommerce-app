package com.example.ecommerce.account;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A registered shopper account whose password is stored only as a {bcrypt} hash.
 */
@Entity
@Table(name = "user_account")
public class UserAccount {

    public static final int MAX_EMAIL_LENGTH = 254;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_BYTES = 72;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", length = 254, nullable = false)
    private String email;

    @Column(name = "password_hash", length = 255, nullable = false)
    private String passwordHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserAccount() {
        // for JPA
    }

    public UserAccount(String email, String passwordHash, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }

    public static String normalizeEmail(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean passwordTooLong(CharSequence raw) {
        return raw != null && raw.toString().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }

    /**
     * Expects the trimmed email before lower-casing (lower-casing folds some non-ASCII characters into ASCII). Checks
     * only non-empty, the length and printable ASCII without spaces; it does not check the email format.
     */
    public static boolean isAcceptableEmail(String trimmedEmail) {
        return trimmedEmail != null && !trimmedEmail.isEmpty() && trimmedEmail.length() <= MAX_EMAIL_LENGTH
                && trimmedEmail.chars().allMatch(UserAccount::isPrintableAsciiWithoutSpace);
    }

    public static boolean isAcceptablePassword(CharSequence raw) {
        return raw != null && raw.length() >= MIN_PASSWORD_LENGTH && !passwordTooLong(raw);
    }

    private static boolean isPrintableAsciiWithoutSpace(int ch) {
        return ch >= '!' && ch <= '~';
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
