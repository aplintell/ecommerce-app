package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.StringUtils;

/** A lock failure that survives the retry gives the generic 503 page and one safe log line (auth-02 AC13). */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ConfirmLockFailureTest {

    private static final String GOOD_SECRET = "Zq9#x123";
    private static final String SAFE_LINE = "Confirmation failed after retry: CannotAcquireLockException";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SignUpService signUpService;

    @Autowired
    private PendingRegistrationRepository repository;

    @Autowired
    private ConfirmationStore store;

    @MockitoBean
    private ConfirmAccountService confirmAccountService;

    @Test
    void secondLockFailureShouldShowTheGenericErrorPage(CapturedOutput output) throws Exception {
        String uuid = UUID.randomUUID().toString();
        String email = "lock-" + uuid + "@example.com";
        String lockDetail = "lock-detail-" + uuid;
        signUpService.signUp(email, GOOD_SECRET);
        List<PendingRegistration> attempts = repository.findByEmailOrderByIdAsc(email);
        String raw = store.issueFor(attempts.get(0).getId());
        when(confirmAccountService.confirm(any())).thenThrow(new CannotAcquireLockException(lockDetail));

        mockMvc.perform(post("/signup/confirm").with(csrf()).param("token", raw))
                .andExpect(status().isServiceUnavailable())
                .andExpect(view().name("error/error"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));

        String log = output.getAll();
        assertThat(StringUtils.countOccurrencesOf(log, SAFE_LINE)).as("one safe log line").isEqualTo(1);
        assertThat(log).as("captured output")
                .doesNotContain(raw)
                .doesNotContain(email)
                .doesNotContain(lockDetail);
    }

    @Test
    void lockFailurePageShouldShowTheSignedInHeader() throws Exception {
        String email = "lock-hdr-" + UUID.randomUUID() + "@example.com";
        when(confirmAccountService.confirm(any())).thenThrow(new CannotAcquireLockException("lock-detail"));

        String html = mockMvc.perform(post("/signup/confirm").with(user(email)).with(csrf()).param("token", "any-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(view().name("error/error"))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).as("lockFailure bypasses GlobalModelAdvice (A6)")
                .contains("Signed in as <strong>" + email + "</strong>");
    }
}
