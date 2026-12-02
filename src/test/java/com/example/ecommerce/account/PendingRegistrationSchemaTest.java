package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class PendingRegistrationSchemaTest {

    private static final String INSERT = "insert into pending_registration "
            + "(email, password_hash, created_at, expires_at) values (?, 'x', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void sameEmailShouldBeStorableTwice() {
        assertV3Applied();
        String email = uniqueEmail();

        jdbc.update(INSERT, email);
        jdbc.update(INSERT, email);

        assertThat(jdbc.queryForObject(
                "select count(*) from pending_registration where email = ?", Integer.class, email)).isEqualTo(2);
    }

    @Test
    void expiresAtShouldBeRequired() {
        assertV3Applied();
        String email = uniqueEmail();

        assertThatThrownBy(() -> jdbc.update(
                "insert into pending_registration (email, password_hash, created_at) "
                        + "values (?, 'x', CURRENT_TIMESTAMP)", email))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void emailShouldHoldAtMost254Characters() {
        assertV3Applied();
        String prefix = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String local = prefix + "a".repeat(64 - prefix.length());
        String email254 = local + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(57) + ".com";
        String email255 = local + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com";
        assertThat(email254).hasSize(254);
        assertThat(email255).hasSize(255);

        jdbc.update(INSERT, email254);

        assertThat(jdbc.queryForObject(
                "select count(*) from pending_registration where email = ?", Integer.class, email254)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update(INSERT, email255))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void noUserAccountTableShouldExist() {
        assertV3Applied();

        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where lower(table_name) = 'user_account'",
                Integer.class)).isZero();
    }

    private void assertV3Applied() {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '3' and success = true "
                        + "and description = 'create pending registration'", Integer.class))
                .as("Flyway V3 create pending registration applied")
                .isEqualTo(1);
    }

    private static String uniqueEmail() {
        return "schema-" + UUID.randomUUID() + "@example.com";
    }
}
