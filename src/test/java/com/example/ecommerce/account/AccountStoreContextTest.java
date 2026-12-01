package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
class AccountStoreContextTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void passwordEncoderBeanShouldBeTheLengthLimitedEncoder() {
        assertThat(context.getBeansOfType(PasswordEncoder.class)).hasSize(1);

        PasswordEncoder encoder = context.getBean(PasswordEncoder.class);

        assertThat(encoder).isInstanceOf(LengthLimitedPasswordEncoder.class);
        assertThat(encoder.encode("Zq9#x123")).startsWith("{bcrypt}");
    }

    @Test
    void flywayShouldApplyV3() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = true and version = '3'", Integer.class);
        assertThat(applied).isEqualTo(1);

        String description = jdbc.queryForObject(
                "select description from flyway_schema_history where version = '3'", String.class);
        assertThat(description).isEqualTo("create user account");
    }

    @Test
    void userAccountTableShouldBeQueryable() {
        // The context is shared with other @SpringBootTest classes, so never assert a row count.
        Long count = jdbc.queryForObject("select count(*) from user_account", Long.class);
        assertThat(count).isNotNull();
    }
}
