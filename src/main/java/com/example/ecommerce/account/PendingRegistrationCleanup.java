package com.example.ecommerce.account;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Removes every pending attempt of an address; their tokens go with them (ON DELETE CASCADE). */
@Component
public class PendingRegistrationCleanup {

    private final JdbcTemplate jdbc;

    public PendingRegistrationCleanup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public int cleanUpAttemptsOf(String normalisedEmail) {
        return jdbc.update("DELETE FROM pending_registration WHERE email = ?", normalisedEmail);
    }
}
