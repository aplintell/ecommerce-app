package com.example.ecommerce.account;

import java.time.Instant;

/** What the confirm page shows for a usable token. {@link #toString()} omits the email. */
public record PendingConfirmation(String email, Instant requestedAt) {

    @Override
    public String toString() {
        return "PendingConfirmation[requestedAt=" + requestedAt + "]";
    }
}
