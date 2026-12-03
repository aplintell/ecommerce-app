package com.example.ecommerce.auth;

/**
 * The login confirmation event could not be published, so no email will be sent.
 */
public class ConfirmationEmailException extends RuntimeException {

    public ConfirmationEmailException(Throwable cause) {
        super("Could not publish the login confirmation event", cause);
    }
}
