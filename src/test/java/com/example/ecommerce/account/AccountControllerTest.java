package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.example.ecommerce.support.HtmlTags;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

/** MockMvc tests of the sign-up page, the PRG flow, validation and the check-email page (AC6 to AC10). */
@SpringBootTest
@AutoConfigureMockMvc
class AccountControllerTest {

    private static final Pattern TITLE = Pattern.compile("<title>([^<]*+)</title>");
    private static final String GENERIC_MESSAGE = "<p>If this email is eligible, we've sent a verification link.</p>";
    private static final String CHECK_EMAIL_URL = "/signup/check-email";
    private static final String GOOD_SECRET = "Zq9#x123";
    private static final String OTHER_SECRET = "Other#9876";
    private static final String ERROR_OPEN = "<p class=\"error\">";
    private static final String EMAIL_255 =
            "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PendingRegistrationRepository repository;

    @Test
    void getSignUpShouldRenderTheEmptyForm() throws Exception {
        String html = body(mockMvc.perform(get("/signup"))
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andReturn());

        Matcher title = TITLE.matcher(html);
        assertThat(title.find()).as("a title is rendered").isTrue();
        assertThat(title.group(1)).isEqualTo("Create an account | Shop");
        assertThat(title.find()).as("exactly one title").isFalse();
        assertThat(html).contains("<h1>Create an account</h1>")
                .contains("action=\"/signup\"")
                .contains("method=\"post\"")
                .contains("<label for=\"email\">Email</label>")
                .contains("<label for=\"password\">Password</label>")
                .contains("<p class=\"muted\" id=\"password-hint\">8 to 72 characters.</p>")
                .contains("<button type=\"submit\" class=\"button primary\">Create account</button>");
        assertThat(HtmlTags.inputTag(html, "_csrf")).contains("type=\"hidden\"");
        String email = HtmlTags.inputTag(html, "email");
        assertThat(email).contains("type=\"email\"")
                .contains("id=\"email\"")
                .contains("autocomplete=\"email\"")
                .doesNotContain("maxlength");
        String secret = HtmlTags.inputTag(html, "password");
        assertThat(secret).contains("type=\"password\"")
                .contains("id=\"password\"")
                .contains("autocomplete=\"new-password\"")
                .contains("aria-describedby=\"password-hint\"")
                .doesNotContain("maxlength");
    }

    @Test
    void validSignUpShouldStoreAPendingAttemptAndRedirect() throws Exception {
        String uuid = UUID.randomUUID().toString();

        mockMvc.perform(signUp("Jane." + uuid + "@Example.com", GOOD_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CHECK_EMAIL_URL))
                .andExpect(flash().attributeCount(0));

        List<PendingRegistration> rows = repository.findByEmailOrderByIdAsc("jane." + uuid + "@example.com");
        assertThat(rows).hasSize(1);
        PendingRegistration row = rows.get(0);
        assertThat(row.getPasswordHash()).startsWith("{bcrypt}$2").doesNotContain(GOOD_SECRET);
        assertThat(Duration.between(row.getCreatedAt(), row.getExpiresAt())).isEqualTo(Duration.ofDays(7));
    }

    @Test
    void repeatSignUpShouldGiveTheIdenticalResponseAndKeepEachAttemptIndependent() throws Exception {
        String uuid = UUID.randomUUID().toString();
        String email = "jane." + uuid + "@example.com";

        MvcResult first = mockMvc.perform(signUp(email, GOOD_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CHECK_EMAIL_URL))
                .andExpect(flash().attributeCount(0))
                .andReturn();
        String firstLocation = first.getResponse().getRedirectedUrl();
        List<PendingRegistration> afterFirst = repository.findByEmailOrderByIdAsc(email);
        assertThat(afterFirst).hasSize(1);
        String firstHash = afterFirst.get(0).getPasswordHash();

        MvcResult second = mockMvc.perform(signUp("JANE." + uuid + "@EXAMPLE.COM", OTHER_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CHECK_EMAIL_URL))
                .andExpect(flash().attributeCount(0))
                .andReturn();
        String secondLocation = second.getResponse().getRedirectedUrl();

        assertThat(firstLocation).isEqualTo(secondLocation);
        String firstBody = body(mockMvc.perform(get(firstLocation)).andReturn());
        String secondBody = body(mockMvc.perform(get(secondLocation)).andReturn());
        assertThat(firstBody).isEqualTo(secondBody).contains(GENERIC_MESSAGE);
        assertThat(secondBody.toLowerCase(Locale.ROOT)).doesNotContain("already").doesNotContain("in use");
        List<PendingRegistration> rows = repository.findByEmailOrderByIdAsc(email);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getPasswordHash()).isEqualTo(firstHash);
    }

    static Stream<Arguments> invalidEmails() {
        String uuid = UUID.randomUUID().toString();
        assertThat(EMAIL_255).hasSize(255);
        return Stream.of(
                Arguments.of("", "Email is required"),
                Arguments.of("   ", "Email is required"),
                Arguments.of("not-an-email", "Email is invalid"),
                Arguments.of("josé-" + uuid + "@example.com", "Email is invalid"),
                Arguments.of(EMAIL_255, "Email must be at most 254 characters"));
    }

    @ParameterizedTest
    @MethodSource("invalidEmails")
    void invalidEmailShouldReRenderWithItsMessage(String email, String message) throws Exception {
        String html = body(mockMvc.perform(signUp(email, GOOD_SECRET))
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andReturn());

        assertThat(html).contains(ERROR_OPEN + message).doesNotContain(GOOD_SECRET);
        Integer rows = jdbc.queryForObject(
                "select count(*) from pending_registration where email = ? or email = ?",
                Integer.class, email, email.toLowerCase(Locale.ROOT));
        assertThat(rows).isZero();
    }

    static Stream<Arguments> invalidSecrets() {
        return Stream.of(
                Arguments.of("Zq9#x12", "Password must be 8 to 72 characters"),
                Arguments.of("a".repeat(73), "Password must be 8 to 72 characters"),
                Arguments.of("€".repeat(25), "Password is too long"),
                Arguments.of(null, "Password is required"));
    }

    @ParameterizedTest
    @MethodSource("invalidSecrets")
    void invalidPasswordShouldReRenderWithItsMessageAndNeverEchoIt(String secret, String message) throws Exception {
        String email = "pw-" + UUID.randomUUID() + "@example.com";

        String html = body(mockMvc.perform(signUp(email, secret))
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andReturn());

        assertThat(html).contains(ERROR_OPEN + message).contains("value=\"" + email + "\"");
        if (secret != null) {
            assertThat(html).doesNotContain(secret);
        }
        Integer rows = jdbc.queryForObject(
                "select count(*) from pending_registration where email = ?", Integer.class, email);
        assertThat(rows).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Zq9#x12", "€€€€€€€€€€€€€€€€€€€€€€€€€", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void invalidPasswordShouldLeaveNoRawPasswordInTheModel(String secret) throws Exception {
        String email = "model-" + UUID.randomUUID() + "@example.com";

        Map<String, Object> model = mockMvc.perform(signUp(email, secret))
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andReturn().getModelAndView().getModel();

        BindingResult result = (BindingResult) model.get(BindingResult.MODEL_KEY_PREFIX + "signUpForm");
        assertThat(result.getFieldErrors("password")).as("password errors are kept").isNotEmpty();
        for (ObjectError error : result.getAllErrors()) {
            if (error instanceof FieldError fieldError) {
                assertThat(fieldError.getRejectedValue()).as("rejected value of " + fieldError.getField())
                        .isNotEqualTo(secret);
            }
        }
        assertThat(result.getFieldValue("email")).isEqualTo(email);
        assertThat(result.getFieldValue("password")).isNull();
        assertThat(model.values()).as("model attributes").doesNotContain(secret);
    }

    @Test
    void checkEmailPageShouldShowOnlyTheGenericMessage() throws Exception {
        String html = body(mockMvc.perform(get(CHECK_EMAIL_URL))
                .andExpect(status().isOk())
                .andExpect(view().name("account/check-email"))
                .andReturn());

        Matcher title = TITLE.matcher(html);
        assertThat(title.find()).as("a title is rendered").isTrue();
        assertThat(title.group(1)).isEqualTo("Check your email | Shop");
        assertThat(title.find()).as("exactly one title").isFalse();
        assertThat(html).contains("<h1>Check your email</h1>");
        int mainStart = html.indexOf("<main");
        int mainEnd = html.indexOf("</main>");
        assertThat(mainStart).as("main element").isNotNegative();
        assertThat(mainEnd).as("main end").isGreaterThan(mainStart);
        String main = html.substring(mainStart, mainEnd);
        assertThat(main).contains(GENERIC_MESSAGE);
        assertThat(StringUtils.countOccurrencesOf(main, "<p")).as("paragraphs inside main").isEqualTo(1);
        assertThat(html).doesNotContain("class=\"muted\"").contains("href=\"/products\"");
    }

    private static MockHttpServletRequestBuilder signUp(String email, String secret) {
        MockHttpServletRequestBuilder request = post("/signup").with(csrf()).param("email", email);
        return secret == null ? request : request.param("password", secret);
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
