package com.example.ecommerce.account;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Email and password rules shared by the sign-up form, the sign-up service and (later) confirm and login.
 */
public final class AccountRules {

    public static final int MAX_EMAIL_LENGTH = 254;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_BYTES = 72;

    private AccountRules() {
    }

    /** Trims and lower-cases with {@link Locale#ROOT}; {@code null} stays {@code null}. */
    public static String normalizeEmail(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * True if the already trimmed email is non-empty, at most 254 characters and printable ASCII without spaces.
     * Call it before lower-casing: {@code toLowerCase} folds some non-ASCII characters (U+212A KELVIN SIGN) into
     * ASCII. The address format itself is checked by the form ({@code @Email}).
     */
    public static boolean isAcceptableEmail(String trimmedEmail) {
        return trimmedEmail != null && !trimmedEmail.isEmpty() && trimmedEmail.length() <= MAX_EMAIL_LENGTH
                && trimmedEmail.chars().allMatch(AccountRules::isPrintableAsciiWithoutSpace);
    }

    /** At least 8 characters and at most 72 UTF-8 bytes (bcrypt reads only 72 bytes). Never trimmed. */
    public static boolean isAcceptablePassword(CharSequence raw) {
        return raw != null && raw.length() >= MIN_PASSWORD_LENGTH && !passwordTooLong(raw);
    }

    /** More than 72 bytes in UTF-8; {@code false} for {@code null}. */
    public static boolean passwordTooLong(CharSequence raw) {
        return raw != null && raw.toString().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }

    private static boolean isPrintableAsciiWithoutSpace(int ch) {
        return ch >= '!' && ch <= '~';
    }
}
