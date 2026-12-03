package com.example.ecommerce.account;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Mutable sign-up form bean. {@link #toString()} never includes the email or the password.
 */
public class SignUpForm {

    @NotBlank(message = "Email is required")
    @Size(max = AccountRules.MAX_EMAIL_LENGTH, message = "Email must be at most 254 characters")
    @Email(message = "Email is invalid")
    private String email;

    @NotNull(message = "Password is required")
    @Size(min = AccountRules.MIN_PASSWORD_LENGTH, max = AccountRules.MAX_PASSWORD_BYTES,
            message = "Password must be 8 to 72 characters")
    private String password;

    /** Removes the password so that it cannot be echoed back. */
    public void clearPassword() {
        this.password = null;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    public String toString() {
        return "SignUpForm[email=" + (email == null ? "none" : "***") + ", password=***]";
    }
}
