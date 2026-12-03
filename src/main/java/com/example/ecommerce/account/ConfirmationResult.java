package com.example.ecommerce.account;

/** A claimed token: its attempt, its email and whether an account was created. {@link #toString()} omits the email. */
public record ConfirmationResult(long attemptId, String email, boolean created) {

    @Override
    public String toString() {
        return "ConfirmationResult[attemptId=" + attemptId + ", created=" + created + "]";
    }
}
