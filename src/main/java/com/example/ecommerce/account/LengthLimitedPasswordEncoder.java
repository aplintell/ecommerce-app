package com.example.ecommerce.account;

import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Delegating password encoder (stores {@code {bcrypt}...} hashes) that never passes a password longer
 * than {@link UserAccount#MAX_PASSWORD_BYTES} UTF-8 bytes to bcrypt: {@link #matches} returns
 * {@code false} for such passwords instead of letting bcrypt throw.
 */
public class LengthLimitedPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Override
    public String encode(CharSequence rawPassword) {
        return delegate.encode(rawPassword);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || UserAccount.passwordTooLong(rawPassword)) {
            return false;
        }
        return delegate.matches(rawPassword, encodedPassword);
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        return delegate.upgradeEncoding(encodedPassword);
    }
}
