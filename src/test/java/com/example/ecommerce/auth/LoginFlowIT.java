package com.example.ecommerce.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.ecommerce.support.AuthContainers;
import com.example.ecommerce.support.AuthIntegrationTest;
import com.example.ecommerce.support.KafkaRecords;
import com.example.ecommerce.support.Mailpit;
import com.example.ecommerce.support.SeedData;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The login flow over HTTP, followed through the database, the Kafka topic and the email in Mailpit.
 */
@AuthIntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class LoginFlowIT {

    private static final String EMAIL = "demo@example.com";
    private static final String PASSWORD = "demo-password-1";
    private static final String BAD_CREDENTIALS = "Invalid email or password.";
    private static final String LINK_INVALID = "This login link is invalid or has expired.";
    private static final Pattern LINK = Pattern.compile(
            "http://localhost:8080/login/confirm\\?token=([A-Za-z0-9_-]{43})(?![A-Za-z0-9_-])");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Value("${app.kafka.topics.login-confirmation}")
    private String topic;

    private final JsonMapper json = JsonMapper.builder().build();
    private Mailpit mailpit;
    private KafkaRecords records;
    private MockHttpSession session;

    /** Number of records and emails already accounted for by {@link #requestLink} in this test. */
    private int emailsReceived;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from login_token");
        mailpit = new Mailpit(AuthContainers.mailpitUrl());
        mailpit.deleteAll();
        records = new KafkaRecords(AuthContainers.KAFKA.getBootstrapServers(), topic);
        session = new MockHttpSession();
        emailsReceived = 0;
    }

    @AfterEach
    void tearDown() {
        records.close();
        jdbc.update("update app_user set enabled = true where email = ?", EMAIL);
    }

    // ---- AC 1: login page ----

    @Test
    void loginPageShowsFormAndGuestsSeeLogInLink() throws Exception {
        MvcResult result = perform(get("/login"));
        String html = body(result);

        assertThat(status(result)).isEqualTo(200);
        String form = formPostingTo(html, "/login");
        assertThat(form).contains("name=\"email\"", "name=\"password\"", "name=\"_csrf\"");

        addLaptopToCart();
        for (String path : List.of("/login", "/login/check-email", "/products", "/cart", "/checkout",
                "/products/" + SeedData.idOf(jdbc, "ELEC-001"))) {
            assertGuestHeader(page(path));
        }
        assertGuestHeader(body(perform(get("/login/confirm"))));
    }

    // ---- AC 2, 3: login request ----

    @ParameterizedTest
    @ValueSource(strings = {EMAIL, " Demo@Example.com "})
    void validCredentialsPublishEventAndSendEmail(String typedEmail) throws Exception {
        MvcResult result = submitLogin(typedEmail, PASSWORD);

        assertThat(status(result)).isEqualTo(302);
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/login/check-email");
        assertThat(page("/login/check-email")).contains("Check your email");

        List<ConsumerRecord<String, String>> published = records.drain();
        assertThat(published).hasSize(1);
        Mailpit.Message mail = mailpit.awaitMessagesTo(EMAIL, 1).getFirst();
        assertThat(mail.subject()).isEqualTo("Confirm your login");
        String raw = tokenIn(mail.text());

        List<Map<String, Object>> rows = tokenRows();
        assertThat(rows).hasSize(1);
        Map<String, Object> row = rows.getFirst();
        assertThat(row.get("user_id")).isEqualTo(demoId());
        assertThat(row.get("used_at")).isNull();
        assertThat(row.get("token_hash")).isEqualTo(sha256Hex(raw));
        assertThat(row.values()).allSatisfy(value -> assertThat(String.valueOf(value)).doesNotContain(raw));
        LocalDateTime createdAt = tokenColumn("created_at", raw);
        LocalDateTime expiresAt = tokenColumn("expires_at", raw);
        assertThat(Duration.between(createdAt, expiresAt)).isEqualTo(Duration.ofMinutes(15));

        ConsumerRecord<String, String> record = published.getFirst();
        assertThat(record.key()).isEqualTo(String.valueOf(demoId()));
        JsonNode value = json.readTree(record.value());
        assertThat(value.propertyNames())
                .containsExactlyInAnyOrder("userId", "email", "displayName", "confirmationUrl", "expiresAt");
        assertThat(value.path("userId").asLong()).isEqualTo(demoId());
        assertThat(value.path("email").asString()).isEqualTo(EMAIL);
        assertThat(value.path("displayName").asString()).isEqualTo("Demo Shopper");
        assertThat(value.path("confirmationUrl").asString())
                .isEqualTo("http://localhost:8080/login/confirm?token=" + raw);
        assertThat(Instant.parse(value.path("expiresAt").asString())).isEqualTo(expiresAt.toInstant(ZoneOffset.UTC));

        assertNotLoggedIn(session);
        // No second email arrives.
        assertThat(mailpit.messagesTo(EMAIL)).hasSize(1);
    }

    @Test
    void forgedHostHeaderDoesNotChangeTheLink() throws Exception {
        perform(post("/login").with(csrf()).header("Host", "evil.example")
                .header("X-Forwarded-Host", "evil.example")
                .param("email", EMAIL).param("password", PASSWORD));

        assertThat(mailpit.awaitMessagesTo(EMAIL, 1).getFirst().text())
                .containsPattern(LINK)
                .doesNotContain("evil.example");
    }

    // ---- AC 4: bad credentials ----

    @Test
    void wrongPasswordUnknownEmailAndDisabledUserLookTheSame() throws Exception {
        String wrongPassword = rejectedLogin(EMAIL, "not-the-password");
        String unknownEmail = rejectedLogin("nobody@example.com", PASSWORD);
        String disabledUser = rejectedLogin("disabled@example.com", PASSWORD);

        assertThat(unknownEmail).isEqualTo(wrongPassword);
        assertThat(disabledUser).isEqualTo(wrongPassword);
        assertThat(tokenRows()).isEmpty();
        assertThat(records.drain()).isEmpty();
        assertThat(mailpit.messagesTo(EMAIL)).isEmpty();
        assertThat(mailpit.messagesTo("disabled@example.com")).isEmpty();
    }

    /** Checks the response of a refused login and returns it without the parts that may differ. */
    private String rejectedLogin(String email, String password) throws Exception {
        MockHttpSession own = new MockHttpSession();
        MvcResult result = mockMvc.perform(post("/login").session(own).with(csrf())
                .param("email", email).param("password", password)).andReturn();
        String html = body(result);

        assertThat(status(result)).isEqualTo(200);
        assertThat(result.getResponse().getRedirectedUrl()).isNull();
        assertThat(html).containsOnlyOnce(BAD_CREDENTIALS);
        assertThat(inputNamed(html, "email")).contains("value=\"" + email + "\"");
        assertThat(inputNamed(html, "password")).doesNotContain("value=");
        assertThat(html).doesNotContain(password);
        assertNotLoggedIn(own);
        return html.replace(email, "EMAIL").replaceAll("name=\"_csrf\" value=\"[^\"]*\"", "name=\"_csrf\"");
    }

    // ---- AC 5: invalid input ----

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''                  | demo-password-1 | Email is required",
            "'   '               | demo-password-1 | Email is required",
            "not-an-email        | demo-password-1 | Email is invalid",
            "demo@example.com    | ''              | Password is required",
            "demo@example.com    | '    '          | Password is required"
    })
    void invalidInputShowsFieldErrors(String email, String password, String error) throws Exception {
        MvcResult result = submitLogin(email, password);

        assertThat(status(result)).isEqualTo(200);
        assertThat(body(result)).contains(error).doesNotContain(BAD_CREDENTIALS);
        assertThat(inputNamed(body(result), "password")).doesNotContain("value=");
        assertThat(tokenRows()).isEmpty();
        assertThat(records.drain()).isEmpty();
        assertNotLoggedIn(session);
    }

    @Test
    void overlongInputShowsFieldErrors() throws Exception {
        String longEmail = "a".repeat(64) + "@" + ("b".repeat(60) + ".").repeat(4) + "com";

        MvcResult result = submitLogin(longEmail, "p".repeat(101));

        assertThat(status(result)).isEqualTo(200);
        assertThat(body(result)).contains("at most 254 characters", "at most 100 characters")
                .doesNotContain("p".repeat(101));
        assertThat(tokenRows()).isEmpty();
        assertThat(records.drain()).isEmpty();
    }

    // ---- AC 8: GET confirm ----

    @Test
    void getConfirmDoesNotConsumeToken() throws Exception {
        String raw = requestLink(session);

        for (int i = 0; i < 2; i++) {
            MvcResult result = perform(get("/login/confirm").param("token", raw));
            assertThat(status(result)).isEqualTo(200);
            assertThat(body(result)).contains("Confirm login");
            assertThat(formPostingTo(body(result), "/login/confirm"))
                    .contains("name=\"_csrf\"", "name=\"token\" value=\"" + raw + "\"");
        }

        assertThat(tokenColumn("used_at", raw)).isNull();
        assertNotLoggedIn(session);
        assertThat(confirm(session, raw).getResponse().getRedirectedUrl()).isEqualTo("/account");
    }

    // ---- AC 9: confirm ----

    @Test
    void confirmLinkLogsUserInAndChangesSessionId() throws Exception {
        addLaptopToCart();
        String raw = requestLink(session);
        String idBefore = session.getId();

        MvcResult result = confirm(session, raw);

        assertThat(status(result)).isEqualTo(302);
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/account");
        assertThat(result.getRequest().getSession(false).getId()).isNotEqualTo(idBefore);
        assertThat(tokenColumn("used_at", raw)).isNotNull();

        SecurityContext context = (SecurityContext) session
                .getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertThat(context.getAuthentication().isAuthenticated()).isTrue();
        assertThat(context.getAuthentication().getPrincipal())
                .isEqualTo(new AuthenticatedUser(demoId(), EMAIL, "Demo Shopper"));
        assertThat(context.getAuthentication().getAuthorities()).extracting(Object::toString)
                .contains("ROLE_USER");
        assertThat(context.getAuthentication().getCredentials()).isNull();

        MvcResult account = perform(get("/account").flashAttrs(result.getFlashMap()));
        assertThat(status(account)).isEqualTo(200);
        assertThat(body(account)).contains("You are logged in as Demo Shopper", EMAIL);

        assertThat(page("/cart")).contains("Aurora 4K Laptop", "Cart (1)");
        for (String path : List.of("/account", "/products", "/cart", "/checkout", "/login", "/login/check-email",
                "/products/" + SeedData.idOf(jdbc, "ELEC-001"))) {
            assertLoggedInHeader(page(path));
        }
        assertLoggedInHeader(body(perform(get("/login/confirm").param("token", raw))));
    }

    /**
     * Uses the tokens the pages really render. {@code csrf()} would swap the token repository and could not
     * show that an old token stops working.
     */
    @Test
    void csrfTokenIsRotatedOnConfirm() throws Exception {
        MvcResult login = perform(post("/login").param("_csrf", csrfTokenOn("/login"))
                .param("email", EMAIL).param("password", PASSWORD));
        assertThat(login.getResponse().getRedirectedUrl()).isEqualTo("/login/check-email");
        String raw = tokenIn(mailpit.awaitMessagesTo(EMAIL, 1).getFirst().text());
        String beforeLogin = csrfTokenOn("/login/confirm?token=" + raw);

        MvcResult confirmed = perform(post("/login/confirm").param("_csrf", beforeLogin).param("token", raw));
        assertThat(confirmed.getResponse().getRedirectedUrl()).isEqualTo("/account");

        assertThat(status(perform(post("/logout").param("_csrf", beforeLogin)))).isEqualTo(403);
        assertThat(session.isInvalid()).isFalse();
        assertThat(status(perform(get("/account")))).isEqualTo(200);

        MvcResult logout = perform(post("/logout").param("_csrf", csrfTokenOn("/account")));
        assertThat(logout.getResponse().getRedirectedUrl()).isEqualTo("/login?logout");
        assertThat(session.isInvalid()).isTrue();
    }

    private String csrfTokenOn(String path) throws Exception {
        String hidden = inputNamed(page(path), "_csrf");
        Matcher matcher = Pattern.compile("value=\"([^\"]+)\"").matcher(hidden);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    // ---- AC 7, 10: links that must not work ----

    @Test
    void olderTokenIsRejectedAfterNewRequest() throws Exception {
        String older = requestLink(session);
        String newer = requestLink(session);

        assertThat(newer).isNotEqualTo(older);
        assertLinkRejected(older);
        assertThat(confirm(session, newer).getResponse().getRedirectedUrl()).isEqualTo("/account");
        assertThat(page("/account")).contains("You are logged in as Demo Shopper");
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        String raw = requestLink(session);
        jdbc.update("update login_token set expires_at = ?", LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));

        assertLinkRejected(raw);
    }

    @Test
    void reusedTokenIsRejected() throws Exception {
        String raw = requestLink(session);
        assertThat(confirm(session, raw).getResponse().getRedirectedUrl()).isEqualTo("/account");

        // Someone else opening the same email gets nothing.
        session = new MockHttpSession();
        assertLinkRejected(raw);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "short", "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "' or 1=1 --"})
    void unknownMalformedOrMissingTokenIsRejected(String token) throws Exception {
        requestLink(session);

        assertLinkRejected(token);
    }

    @Test
    void userDisabledAfterRequestingLinkCannotConfirm() throws Exception {
        String raw = requestLink(session);
        jdbc.update("update app_user set enabled = false where email = ?", EMAIL);

        MvcResult result = confirm(session, raw);

        assertThat(status(result)).isEqualTo(400);
        assertThat(body(result)).contains(LINK_INVALID);
        assertNotLoggedIn(session);
    }

    // ---- AC 11: public and protected pages ----

    @Test
    void guestIsRedirectedFromAccountAndOtherPagesStayPublic() throws Exception {
        for (String path : List.of("/account", "/account/", "/account/anything")) {
            MvcResult result = perform(get(path));
            assertThat(status(result)).as(path).isEqualTo(302);
            assertThat(result.getResponse().getRedirectedUrl()).as(path).endsWith("/login");
        }
        addLaptopToCart();
        for (String path : List.of("/products", "/products/" + SeedData.idOf(jdbc, "ELEC-001"), "/cart",
                "/checkout", "/login", "/login/check-email", "/css/app.css")) {
            assertThat(status(perform(get(path)))).as(path).isEqualTo(200);
        }
    }

    // ---- AC 12: logout ----

    @Test
    void logoutInvalidatesSession() throws Exception {
        confirm(session, requestLink(session));
        assertThat(status(perform(get("/account")))).isEqualTo(200);

        MvcResult result = perform(post("/logout").with(csrf()));

        assertThat(status(result)).isEqualTo(302);
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/login?logout");
        assertThat(session.isInvalid()).isTrue();
        assertThat(result.getResponse().getCookie("JSESSIONID").getMaxAge()).isZero();

        session = new MockHttpSession();
        String loginPage = body(perform(get("/login?logout")));
        assertThat(loginPage).contains("You have been logged out.");
        assertGuestHeader(loginPage);
        assertNotLoggedIn(session);
    }

    @Test
    void getLogoutDoesNotLogOut() throws Exception {
        confirm(session, requestLink(session));

        perform(get("/logout"));

        assertThat(session.isInvalid()).isFalse();
        assertThat(status(perform(get("/account")))).isEqualTo(200);
    }

    // ---- AC 13: CSRF ----

    @Test
    void postsWithoutCsrfAreRejected() throws Exception {
        for (MockHttpServletRequestBuilder login : List.of(
                post("/login"), post("/login").with(csrf().useInvalidToken()))) {
            assertThat(status(perform(login.param("email", EMAIL).param("password", PASSWORD)))).isEqualTo(403);
        }
        assertThat(tokenRows()).isEmpty();
        assertThat(records.drain()).isEmpty();

        String raw = requestLink(session);
        for (MockHttpServletRequestBuilder confirm : List.of(
                post("/login/confirm"), post("/login/confirm").with(csrf().useInvalidToken()))) {
            assertThat(status(perform(confirm.param("token", raw)))).isEqualTo(403);
        }
        assertThat(tokenColumn("used_at", raw)).isNull();
        assertNotLoggedIn(session);

        confirm(session, raw);
        for (MockHttpServletRequestBuilder logout : List.of(
                post("/logout"), post("/logout").with(csrf().useInvalidToken()))) {
            assertThat(status(perform(logout))).isEqualTo(403);
        }
        assertThat(session.isInvalid()).isFalse();
        assertThat(status(perform(get("/account")))).isEqualTo(200);
    }

    // ---- AC 14: logs ----

    @Test
    void logsContainNoSecrets(CapturedOutput output) throws Exception {
        submitLogin(EMAIL, "wrong-password-93751");
        submitLogin("nobody@example.com", PASSWORD);
        String raw = requestLink(session);
        perform(get("/login/confirm").param("token", raw));
        confirm(session, raw);
        perform(get("/account"));
        confirm(new MockHttpSession(), raw);
        perform(post("/logout").with(csrf()));

        // The consumer's line proves that its output is captured too.
        assertThat(output.getAll()).contains("Sending login confirmation email for user " + demoId());
        assertThat(output.getAll())
                .doesNotContain(PASSWORD, "wrong-password-93751", raw, "/login/confirm?token=")
                .doesNotContainIgnoringCase(EMAIL)
                .doesNotContain("nobody@example.com", "Using generated security password");
    }

    // ---- helpers ----

    private MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
        if (session.isInvalid()) {
            session = new MockHttpSession();
        }
        return mockMvc.perform(request.session(session)).andReturn();
    }

    private String page(String path) throws Exception {
        MvcResult result = perform(get(path));
        assertThat(status(result)).as(path).isEqualTo(200);
        return body(result);
    }

    private MvcResult submitLogin(String email, String password) throws Exception {
        return perform(post("/login").with(csrf()).param("email", email).param("password", password));
    }

    /** Logs in with the right password and returns the token from the link in the new email. */
    private String requestLink(MockHttpSession own) throws Exception {
        List<String> known = mailpit.messagesTo(EMAIL).stream().map(Mailpit.Message::text).toList();
        MvcResult result = mockMvc.perform(post("/login").session(own).with(csrf())
                .param("email", EMAIL).param("password", PASSWORD)).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/login/check-email");

        List<Mailpit.Message> mails = mailpit.awaitMessagesTo(EMAIL, ++emailsReceived);
        String text = mails.stream().map(Mailpit.Message::text).filter(body -> !known.contains(body))
                .findFirst().orElseThrow();
        return tokenIn(text);
    }

    private MvcResult confirm(MockHttpSession own, String token) throws Exception {
        return mockMvc.perform(post("/login/confirm").session(own).with(csrf()).param("token", token)).andReturn();
    }

    /** AC 10: GET and POST answer 400, nobody is logged in and no token row changes. */
    private void assertLinkRejected(String token) throws Exception {
        List<Map<String, Object>> before = tokenRows();
        for (MockHttpServletRequestBuilder request : List.of(
                get("/login/confirm"), post("/login/confirm").with(csrf()))) {
            if (token != null) {
                request.param("token", token);
            }
            MvcResult result = perform(request);
            assertThat(status(result)).isEqualTo(400);
            assertThat(body(result)).contains(LINK_INVALID);
            assertThat(body(result).substring(body(result).indexOf("<main"))).contains("href=\"/login\"");
        }
        assertThat(tokenRows()).isEqualTo(before);
        assertNotLoggedIn(session);
    }

    private void assertNotLoggedIn(MockHttpSession own) throws Exception {
        MvcResult result = mockMvc.perform(get("/account").session(own)).andReturn();
        assertThat(status(result)).isEqualTo(302);
        assertThat(result.getResponse().getRedirectedUrl()).endsWith("/login");
    }

    private void addLaptopToCart() throws Exception {
        MvcResult result = perform(post("/cart/items").with(csrf())
                .param("productId", String.valueOf(SeedData.idOf(jdbc, "ELEC-001")))
                .param("quantity", "1"));
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/cart");
    }

    private List<Map<String, Object>> tokenRows() {
        return jdbc.queryForList("select * from login_token order by id");
    }

    private LocalDateTime tokenColumn(String column, String raw) {
        return jdbc.queryForObject("select " + column + " from login_token where token_hash = ?",
                (rs, i) -> rs.getObject(1, LocalDateTime.class), sha256Hex(raw));
    }

    private long demoId() {
        return jdbc.queryForObject("select id from app_user where email = ?", Long.class, EMAIL);
    }

    private static String tokenIn(String mailText) {
        Matcher matcher = LINK.matcher(mailText);
        assertThat(matcher.find()).as("confirmation link in the email").isTrue();
        return matcher.group(1);
    }

    private static void assertGuestHeader(String html) {
        assertThat(header(html)).contains("href=\"/login\"", ">Log in<")
                .doesNotContain("Log out", "Demo Shopper");
    }

    private static void assertLoggedInHeader(String html) {
        assertThat(header(html)).contains("Demo Shopper", "Log out").doesNotContain("href=\"/login\"");
        assertThat(formPostingTo(header(html), "/logout")).contains("name=\"_csrf\"", "Log out");
    }

    private static String header(String html) {
        return html.substring(html.indexOf("<header"), html.indexOf("</header>"));
    }

    /** The markup of the one form that posts to the given action. */
    private static String formPostingTo(String html, String action) {
        Matcher matcher = Pattern.compile("(?s)<form\\b[^>]*>.*?</form>").matcher(html);
        while (matcher.find()) {
            String form = matcher.group();
            String tag = form.substring(0, form.indexOf('>') + 1);
            if (tag.contains("action=\"" + action + "\"") && tag.contains("method=\"post\"")) {
                return form;
            }
        }
        throw new AssertionError("No POST form for " + action);
    }

    private static String inputNamed(String html, String name) {
        Matcher matcher = Pattern.compile("<input\\b[^>]*name=\"" + name + "\"[^>]*>").matcher(html);
        assertThat(matcher.find()).as("input " + name).isTrue();
        return matcher.group();
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String sha256Hex(String raw) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
