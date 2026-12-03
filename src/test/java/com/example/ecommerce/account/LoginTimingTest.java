package com.example.ecommerce.account;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/** Unknown, pending and wrong-password logins each cost exactly one password check (auth-03 AC6, A3). */
@SpringBootTest
@AutoConfigureMockMvc
class LoginTimingTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SignUpService signUpService;

    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "pending", "wrong"})
    void everyFailureShouldCostOnePasswordCheck(String kind) throws Exception {
        String uuid = UUID.randomUUID().toString();
        String typedSecret = "Ty9#" + uuid.substring(0, 8);
        String email = failureFor(kind, uuid, typedSecret);
        clearInvocations(passwordEncoder);

        mockMvc.perform(post("/login").with(csrf()).param("email", email).param("password", typedSecret));

        verify(passwordEncoder, times(1)).matches(eq(typedSecret), anyString());
    }

    /** Sets up one failure kind and returns the email to type. */
    private String failureFor(String kind, String uuid, String typedSecret) {
        return switch (kind) {
            case "unknown" -> "unknown-" + uuid + "@example.com";
            case "pending" -> {
                String pending = "pending-" + uuid + "@example.com";
                signUpService.signUp(pending, typedSecret);
                yield pending;
            }
            case "wrong" -> confirmedAccount("wrong", "Ok9#" + uuid.substring(9, 13) + "abcd");
            default -> throw new IllegalArgumentException(kind);
        };
    }

    // a confirmed account, inserted directly; returns its normalised email
    private String confirmedAccount(String prefix, String secret) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                email, passwordEncoder.encode(secret), LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
        return email;
    }
}
