package com.example.ecommerce.account;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Login users come only from confirmed accounts ({@code user_account}); a pending sign-up is not a user.
 * Every miss throws the same exception, which Spring Security turns into the generic failure (auth-03 A3).
 */
@Service
public class AccountUserDetailsService implements UserDetailsService {

    private static final String UNKNOWN = "Unknown account";

    private final UserAccountRepository accounts;

    public AccountUserDetailsService(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        String trimmed = username == null ? null : username.trim();
        if (!AccountRules.isAcceptableEmail(trimmed)) {
            throw new UsernameNotFoundException(UNKNOWN);
        }
        UserAccount account = accounts.findByEmail(AccountRules.normalizeEmail(trimmed))
                .orElseThrow(() -> new UsernameNotFoundException(UNKNOWN));
        return User.withUsername(account.getEmail())
                .password(account.getPasswordHash())
                .roles("USER")
                .build();
    }
}
