package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.example.ecommerce.support.HtmlTags;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** MockMvc tests of the confirm page, the POST button, the confirmed and invalid pages (auth-02 AC6 to AC12, AC15). */
@SpringBootTest
@AutoConfigureMockMvc
class ConfirmControllerTest {

    private static final Pattern TITLE = Pattern.compile("<title>([^<]*+)</title>");
    private static final String GOOD_SECRET = "Zq9#x123";
    private static final String OTHER_SECRET = "Other#9876";
    private static final String CONFIRM_URL = "/signup/confirm";
    private static final String CONFIRMED_URL = "/signup/confirmed";
    private static final String INVALID_URL = "/signup/confirm/invalid";
    private static final String INVALID_VIEW = "account/confirm-invalid";
    private static final String INVALID_H1 = "<h1>This link is invalid or has expired.</h1>";
    private static final String REFERRER_POLICY = "Referrer-Policy";
    private static final String NO_REFERRER = "no-referrer";
    private static final String SIGNUP_LINK = "href=\"/signup";
    private static final Instant ATTEMPT_CREATED_AT = Instant.parse("2026-12-03T10:02:30Z");
    private static final LocalDateTime EXISTING_CREATED_AT = LocalDateTime.of(2026, 12, 3, 10, 0, 0, 123_456_000);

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

    @Autowired
    private PasswordEncoder encoder;

    @Test
    void getWithAUsableTokenShouldShowTheAddressTimeAndButtonAndChangeNothing() throws Exception {
        String email = "conf-" + UUID.randomUUID() + "@example.com";
        long attemptId = insertAttempt(email, encoder.encode(GOOD_SECRET), ATTEMPT_CREATED_AT,
                Instant.now().plus(Duration.ofDays(7)));
        String raw = store.issueFor(attemptId);

        String html = body(mockMvc.perform(get(CONFIRM_URL).param("token", raw))
                .andExpect(status().isOk())
                .andExpect(view().name("account/confirm"))
                .andExpect(header().string(REFERRER_POLICY, NO_REFERRER))
                .andReturn());

        assertSingleTitle(html, "Confirm your email address | Shop");
        assertThat(html).contains("<h1>Confirm your email address</h1>")
                .contains("<strong>" + email + "</strong>")
                .contains("<p>Sign-up requested at 2026-12-03 10:02 UTC</p>")
                .contains("<p class=\"muted\">If you did not sign up at that time, close this page.</p>")
                .contains("action=\"/signup/confirm\"")
                .contains("method=\"post\"")
                .contains("<input type=\"hidden\" name=\"token\" value=\"" + raw + "\">")
                .contains("<button type=\"submit\" class=\"button primary\">Confirm my email</button>")
                .doesNotContain(SIGNUP_LINK);
        assertThat(HtmlTags.inputTag(html, "_csrf")).contains("type=\"hidden\"");
        assertThat(accountCount(email)).as("GET creates no account").isZero();
        assertThat(usedAt(raw)).as("GET leaves the token unused").isNull();
    }

    static Stream<Arguments> unusableTokens() {
        return Stream.of(
                Arguments.of("missing", null),
                Arguments.of("malformed", "abc"),
                Arguments.of("unknown well-formed", TokenCodec.generate(new SecureRandom())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableTokens")
    void getWithAnUnusableTokenShouldShowTheInvalidPage(String label, String token) throws Exception {
        MockHttpServletRequestBuilder request = get(CONFIRM_URL);
        if (token != null) {
            request = request.param("token", token);
        }

        String html = body(mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(view().name(INVALID_VIEW))
                .andReturn());

        assertThat(html).as(label).contains(INVALID_H1);
    }

    @Test
    void postShouldCreateTheAccountFromThatAttemptAndRemoveAllAttempts() throws Exception {
        String email = uniqueEmail();
        signUpService.signUp(email, GOOD_SECRET);
        signUpService.signUp(email, OTHER_SECRET);
        List<PendingRegistration> attempts = repository.findByEmailOrderByIdAsc(email);
        assertThat(attempts).as("two attempts").hasSize(2);
        String raw = store.issueFor(attempts.get(0).getId());

        mockMvc.perform(post(CONFIRM_URL).with(csrf()).param("token", raw))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONFIRMED_URL))
                .andExpect(header().string(REFERRER_POLICY, NO_REFERRER));

        assertThat(accountCount(email)).isEqualTo(1);
        String storedHash = jdbc.queryForObject("SELECT password_hash FROM user_account WHERE email = ?",
                String.class, email);
        assertThat(encoder.matches(GOOD_SECRET, storedHash)).as("the confirmed attempt's secret").isTrue();
        assertThat(encoder.matches(OTHER_SECRET, storedHash)).as("the other attempt's secret").isFalse();
        assertThat(repository.findByEmailOrderByIdAsc(email)).as("attempts left").isEmpty();
        for (PendingRegistration attempt : attempts) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM confirmation_token WHERE pending_registration_id = ?",
                    Integer.class, attempt.getId())).as("tokens of attempt " + attempt.getId()).isZero();
        }
    }

    @Test
    void postForAnAddressThatHasAnAccountShouldCreateNothing() throws Exception {
        String email = uniqueEmail();
        jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                email, "H0", EXISTING_CREATED_AT);
        Long existingId = jdbc.queryForObject("SELECT id FROM user_account WHERE email = ?", Long.class, email);
        String raw = issueForNewAttempt(email);

        mockMvc.perform(post(CONFIRM_URL).with(csrf()).param("token", raw))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONFIRMED_URL));

        assertThat(accountCount(email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT id FROM user_account WHERE email = ?", Long.class, email))
                .isEqualTo(existingId);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM user_account WHERE email = ?",
                String.class, email)).isEqualTo("H0");
        assertThat(jdbc.queryForObject("SELECT created_at FROM user_account WHERE email = ?",
                LocalDateTime.class, email)).isEqualTo(EXISTING_CREATED_AT);
    }

    @Test
    void postingAUsedTokenShouldRedirectToTheInvalidPage() throws Exception {
        String email = uniqueEmail();
        String raw = issueForNewAttempt(email);
        mockMvc.perform(post(CONFIRM_URL).with(csrf()).param("token", raw))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONFIRMED_URL));

        mockMvc.perform(post(CONFIRM_URL).with(csrf()).param("token", raw))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(INVALID_URL));

        String invalidPage = body(mockMvc.perform(get(INVALID_URL))
                .andExpect(status().isOk())
                .andExpect(view().name(INVALID_VIEW))
                .andReturn());
        assertThat(invalidPage).contains(INVALID_H1);
        String getAgain = body(mockMvc.perform(get(CONFIRM_URL).param("token", raw))
                .andExpect(status().isOk())
                .andExpect(view().name(INVALID_VIEW))
                .andReturn());
        assertThat(getAgain).as("GET with the used token").contains(INVALID_H1);
        assertThat(accountCount(email)).isEqualTo(1);
    }

    @Test
    void postWithoutCsrfShouldBeForbiddenAndCreateNothing() throws Exception {
        String email = uniqueEmail();
        String raw = issueForNewAttempt(email);

        mockMvc.perform(post(CONFIRM_URL).param("token", raw))
                .andExpect(status().isForbidden());

        assertThat(accountCount(email)).as("no account without CSRF").isZero();
        assertThat(usedAt(raw)).as("the token stays unused").isNull();
    }

    @Test
    void confirmedAndInvalidPagesShouldShowTheirText() throws Exception {
        String confirmed = body(mockMvc.perform(get(CONFIRMED_URL))
                .andExpect(status().isOk())
                .andExpect(view().name("account/confirmed"))
                .andReturn());
        String invalid = body(mockMvc.perform(get(INVALID_URL))
                .andExpect(status().isOk())
                .andExpect(view().name(INVALID_VIEW))
                .andReturn());

        assertSingleTitle(confirmed, "Email confirmed | Shop");
        assertThat(confirmed).contains("<h1>Email confirmed</h1>")
                .contains("<p>Your email address is confirmed. You can now log in.</p>")
                .doesNotContain(SIGNUP_LINK);
        assertSingleTitle(invalid, "Link not valid | Shop");
        assertThat(invalid).contains(INVALID_H1)
                .contains("<p>Each link works once, for at most 24 hours. "
                        + "If you have already confirmed your address, you can log in.</p>")
                .contains("<p>Otherwise, sign up again to receive a new link.</p>")
                .doesNotContain(SIGNUP_LINK);
    }

    @Test
    void signUpAloneShouldCreateNoAccount() {
        String email = uniqueEmail();

        signUpService.signUp(email, GOOD_SECRET);

        assertThat(repository.findByEmailOrderByIdAsc(email)).as("the attempt is stored").hasSize(1);
        assertThat(accountCount(email)).as("sign-up alone creates no account").isZero();
    }

    private String issueForNewAttempt(String email) {
        signUpService.signUp(email, GOOD_SECRET);
        List<PendingRegistration> attempts = repository.findByEmailOrderByIdAsc(email);
        return store.issueFor(attempts.get(attempts.size() - 1).getId());
    }

    private int accountCount(String email) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM user_account WHERE email = ?", Integer.class, email);
        return count == null ? 0 : count;
    }

    private LocalDateTime usedAt(String raw) {
        return jdbc.queryForObject("SELECT used_at FROM confirmation_token WHERE token_hash = ?",
                LocalDateTime.class, TokenCodec.sha256Hex(raw));
    }

    // inserts a pending attempt directly; returns its id
    private long insertAttempt(String email, String hash, Instant createdAt, Instant expiresAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO pending_registration "
                    + "(email, password_hash, created_at, expires_at) VALUES (?, ?, ?, ?)", new String[] {"id"});
            ps.setString(1, email);
            ps.setString(2, hash);
            ps.setObject(3, LocalDateTime.ofInstant(createdAt, ZoneOffset.UTC));
            ps.setObject(4, LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    private static void assertSingleTitle(String html, String expected) {
        Matcher title = TITLE.matcher(html);
        assertThat(title.find()).as("a title is rendered").isTrue();
        assertThat(title.group(1)).isEqualTo(expected);
        assertThat(title.find()).as("exactly one title").isFalse();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String uniqueEmail() {
        return "confctl-" + UUID.randomUUID() + "@example.com";
    }
}
