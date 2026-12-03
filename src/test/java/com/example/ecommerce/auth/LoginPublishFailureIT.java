package com.example.ecommerce.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * AC 6 with a real failure: the broker address points at a port where nothing listens, so the real
 * producer times out. Nothing is mocked.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=localhost:1")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class LoginPublishFailureIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void kafkaSendFailureShowsError(CapturedOutput output) throws Exception {
        MockHttpSession session = new MockHttpSession();

        MvcResult result = mockMvc.perform(post("/login").session(session).with(csrf())
                .param("email", "demo@example.com").param("password", "demo-password-1")).andReturn();

        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getRedirectedUrl()).isNull();
        assertThat(html)
                .contains("We could not send the confirmation email. Please try again.")
                .contains("action=\"/login\"", "value=\"demo@example.com\"")
                .doesNotContain("demo-password-1", "Invalid email or password.");

        MvcResult account = mockMvc.perform(get("/account").session(session)).andReturn();
        assertThat(account.getResponse().getStatus()).isEqualTo(302);
        assertThat(account.getResponse().getRedirectedUrl()).endsWith("/login");

        // The orphan token stays behind; nobody has its raw value (A8).
        assertThat(jdbc.queryForObject("select count(*) from login_token where used_at is null", Integer.class))
                .isEqualTo(1);

        // The producer listener ran for the failed record, and the app logged the user id only.
        assertThat(output.getAll())
                .contains("Exception thrown when sending a message")
                .contains("Could not publish the login confirmation for user");
        assertThat(output.getAll())
                .doesNotContainIgnoringCase("demo@example.com")
                .doesNotContain("demo-password-1", "Demo Shopper", "/login/confirm", "token=");

        // Browsing still works without Kafka (A14).
        assertThat(mockMvc.perform(get("/products")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
