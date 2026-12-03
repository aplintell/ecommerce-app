package com.example.ecommerce.auth;

import java.time.Instant;

/**
 * Event asking for a login confirmation email. The URL holds the raw login token,
 * so the event must never be logged; {@code toString()} masks it anyway.
 */
public record LoginConfirmationRequested(Long userId, String email, String displayName, String confirmationUrl,
                                         Instant expiresAt) {

    @Override
    public String toString() {
        return "LoginConfirmationRequested[userId=" + userId
                + ", email=***, displayName=***, confirmationUrl=***, expiresAt=" + expiresAt + "]";
    }
}
