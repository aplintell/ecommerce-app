package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;

@SpringBootTest
class PasswordEncoderBeanTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void passwordEncoderBeanShouldBeTheLengthLimitedEncoder() {
        // Given the application context, when the PasswordEncoder beans are listed
        Map<String, PasswordEncoder> encoders = context.getBeansOfType(PasswordEncoder.class);

        // Then there is exactly one, and it is the length-limited encoder
        assertThat(encoders).hasSize(1);
        assertThat(encoders.values()).singleElement().isInstanceOf(LengthLimitedPasswordEncoder.class);
    }
}
