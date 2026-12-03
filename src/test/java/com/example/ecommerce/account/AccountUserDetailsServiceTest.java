package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@ExtendWith(MockitoExtension.class)
class AccountUserDetailsServiceTest {

    private static final String HASH = "{bcrypt}stub-hash";
    private static final Instant CREATED = Instant.parse("2026-12-02T10:00:00Z");

    @Mock
    private UserAccountRepository accounts;

    private AccountUserDetailsService service;

    @BeforeEach
    void setUp() {
        service = new AccountUserDetailsService(accounts);
    }

    @Test
    void knownAccountShouldGiveItsEmailHashAndUserRole() {
        String email = "ud-" + UUID.randomUUID() + "@example.com";
        when(accounts.findByEmail(email)).thenReturn(Optional.of(new UserAccount(email, HASH, CREATED)));

        UserDetails user = service.loadUserByUsername(typedAs(email));

        assertThat(user).isNotNull();
        assertThat(user.getUsername()).isEqualTo(email);
        assertThat(user.getPassword()).isEqualTo(HASH);
        assertThat(user.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_USER");
    }

    @Test
    void emailShouldBeTrimmedAndLowerCasedBeforeTheLookup() {
        String email = "ud-" + UUID.randomUUID() + "@example.com";
        when(accounts.findByEmail(email)).thenReturn(Optional.of(new UserAccount(email, HASH, CREATED)));

        UserDetails user = service.loadUserByUsername(typedAs(email));

        assertThat(user).as("the lookup with the normalised email finds the account").isNotNull();
        verify(accounts).findByEmail(email);
    }

    @Test
    void unknownEmailShouldThrowWithAGenericMessage() {
        String email = "ud-" + UUID.randomUUID() + "@example.com";
        when(accounts.findByEmail(email)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.loadUserByUsername(email))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessage("Unknown account");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "a b@example.com")
    void unacceptableEmailShouldThrowWithoutALookup(String username) {
        assertThatThrownBy(() -> service.loadUserByUsername(username))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessage("Unknown account");

        verifyNoInteractions(accounts);
    }

    /** "ud-x@example.com" typed as "  UD-X@Example.com " (AC1). */
    private static String typedAs(String normalisedEmail) {
        String local = normalisedEmail.substring(0, normalisedEmail.indexOf('@'));
        return "  " + local.toUpperCase(Locale.ROOT) + "@Example.com ";
    }
}
