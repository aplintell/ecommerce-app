package com.example.ecommerce.auth;

import java.io.Serializable;

/**
 * The logged-in user as kept in the HTTP session.
 */
public record AuthenticatedUser(Long id, String email, String displayName) implements Serializable {

    /** Spring Security uses this as the authentication name, so it must not contain the email. */
    @Override
    public String toString() {
        return "AuthenticatedUser[id=" + id + "]";
    }
}
