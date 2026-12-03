package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** A failing best-effort cleanup never changes the confirm response and logs the attempt id only (auth-02 AC14). */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ConfirmCleanupFailureTest {

    private static final String GOOD_SECRET = "Zq9#x123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SignUpService signUpService;

    @Autowired
    private PendingRegistrationRepository repository;

    @Autowired
    private ConfirmationStore store;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private PendingRegistrationCleanup cleanup;

    @Test
    void failingCleanupShouldStillConfirm(CapturedOutput output) throws Exception {
        String uuid = UUID.randomUUID().toString();
        String email = "cleanup-" + uuid + "@example.com";
        signUpService.signUp(email, GOOD_SECRET);
        List<PendingRegistration> attempts = repository.findByEmailOrderByIdAsc(email);
        long attemptId = attempts.get(0).getId();
        String raw = store.issueFor(attemptId);
        when(cleanup.cleanUpAttemptsOf(anyString())).thenThrow(new DataAccessResourceFailureException("cleanup down"));

        mockMvc.perform(post("/signup/confirm").with(csrf()).param("token", raw))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/signup/confirmed"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE email = ?", Integer.class, email))
                .as("the account exists").isEqualTo(1);
        assertThat(repository.findByEmailOrderByIdAsc(email)).as("the attempts are still there").hasSize(1);
        assertThat(output.getAll())
                .contains("Cleanup after confirming attempt " + attemptId + " failed")
                .doesNotContain(uuid);
    }
}
