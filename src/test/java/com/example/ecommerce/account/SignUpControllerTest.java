package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.example.ecommerce.support.SeedData;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.validation.BindingResult;

/**
 * Sign-up page through MockMvc with the real service and database. Test contexts may share one H2
 * database, so every test uses unique emails and never assumes {@code user_account} is empty.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SignUpControllerTest {

    private static final String RAW_PASSWORD = "s3cret-pass";
    private static final String VALID_PASSWORD = "Zq9#Valid-Pass";
    private static final String SUCCESS_MESSAGE = "Your account has been created.";
    private static final String FAILED_MESSAGE = "Could not create an account with these details.";
    private static final String BOOK_NAME = "Clean Architecture Handbook";
    private static final Pattern PASSWORD_INPUT = Pattern.compile("<input[^>]*name=\"password\"[^>]*>");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /** Fresh session per test; shared by all requests within one test. */
    private MockHttpSession session;

    private long bookId;

    @BeforeEach
    void setUp() {
        session = new MockHttpSession();
        bookId = SeedData.idOf(jdbc, "BOOK-001");
    }

    // ---- helpers ----

    private static String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private ResultActions signUp(String email, String password) throws Exception {
        return mockMvc.perform(post("/signup").session(session).with(csrf())
                .param("email", email)
                .param("password", password));
    }

    private void addBookToCart() throws Exception {
        mockMvc.perform(post("/cart/items").session(session).with(csrf())
                        .param("productId", String.valueOf(bookId))
                        .param("quantity", "1"))
                .andExpect(status().isFound());
    }

    private String page(String path) throws Exception {
        return mockMvc.perform(get(path).session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int countByEmail(String email) {
        return jdbc.queryForObject("select count(*) from user_account where email = ?", Integer.class, email);
    }

    private String hashOf(String email) {
        return jdbc.queryForObject("select password_hash from user_account where email = ?", String.class, email);
    }

    private static String singlePasswordInput(String html) {
        Matcher matcher = PASSWORD_INPUT.matcher(html);
        List<String> tags = new ArrayList<>();
        while (matcher.find()) {
            tags.add(matcher.group());
        }
        assertThat(tags).as("password input tags").hasSize(1);
        return tags.get(0);
    }

    private void assertSessionHasNoSecrets(String... secrets) throws Exception {
        List<String> names = Collections.list(session.getAttributeNames());
        assertThat(names).isNotEmpty();
        for (String name : names) {
            Object value = session.getAttribute(name);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(value);
            }
            String serializedLatin1 = bytes.toString(StandardCharsets.ISO_8859_1);
            String serializedUtf8 = bytes.toString(StandardCharsets.UTF_8);
            String asText = String.valueOf(value);
            for (String secret : secrets) {
                assertThat(serializedLatin1).as("serialized session attribute %s", name).doesNotContain(secret);
                assertThat(serializedUtf8).as("serialized session attribute %s", name).doesNotContain(secret);
                assertThat(asText).as("session attribute %s", name).doesNotContain(secret);
            }
        }
    }

    // ---- AC5: sign-up page ----

    @Test
    void getSignupShouldRenderFormWithCsrfAndEmptyPassword() throws Exception {
        MvcResult result = mockMvc.perform(get("/signup").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andExpect(model().attributeExists("signUpForm"))
                .andReturn();
        String html = body(result);

        assertThat(html).contains("<title>Sign up | Shop</title>", "Create an account", "action=\"/signup\"",
                "name=\"email\"", "name=\"password\"", "name=\"_csrf\"");
        assertThat(html).containsPattern("<form[^>]*action=\"/signup\"[^>]*method=\"post\"");
        assertThat(singlePasswordInput(html)).doesNotContain("value=");
    }

    // ---- AC1: successful sign-up ----

    @Test
    void validSignupShouldCreateAccountRedirectWithFlashAndKeepCart() throws Exception {
        String id = UUID.randomUUID().toString();
        String expectedEmail = "jane.doe-" + id + "@example.com";
        addBookToCart();

        signUp("  Jane.Doe-" + id + "@Example.com ", RAW_PASSWORD)
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"))
                .andExpect(flash().attribute("success", SUCCESS_MESSAGE))
                .andExpect(unauthenticated());

        assertThat(countByEmail(expectedEmail)).isEqualTo(1);
        String hash = hashOf(expectedEmail);
        assertThat(hash).startsWith("{bcrypt}").isNotEqualTo(RAW_PASSWORD);
        assertThat(jdbc.queryForObject("select created_at from user_account where email = ?", Object.class,
                expectedEmail)).isNotNull();

        assertThat(page("/products")).contains(SUCCESS_MESSAGE, "Cart (1)");
        mockMvc.perform(get("/products").session(session)).andExpect(unauthenticated());
        assertThat(page("/cart")).contains(BOOK_NAME);
    }

    // ---- AC2: validation ----

    static Stream<Arguments> invalidSignups() {
        String longEmail = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58)
                + ".com";
        assertThat(longEmail).hasSize(255);
        String longAscii = "Zq9#" + "x".repeat(69);
        assertThat(longAscii).hasSize(73);
        String multiByte = "é€".repeat(30);
        assertThat(multiByte).hasSize(60);
        assertThat(multiByte.getBytes(StandardCharsets.UTF_8)).hasSize(150);
        return Stream.of(
                Arguments.of("", VALID_PASSWORD, "Email is required", false),
                Arguments.of("not-an-email", VALID_PASSWORD, "Email is invalid", false),
                Arguments.of(longEmail, VALID_PASSWORD, "Email must be at most 254 characters", false),
                Arguments.of(uniqueEmail("blank-pw"), "", "Password is required", true),
                Arguments.of(uniqueEmail("short-pw"), "Zq9#x", "Password must be between 8 and 72 characters",
                        false),
                Arguments.of(uniqueEmail("long-pw"), longAscii, "Password must be between 8 and 72 characters",
                        false),
                Arguments.of(uniqueEmail("bytes-pw"), multiByte, "Password is too long", false));
    }

    @ParameterizedTest(name = "[{index}] {2}")
    @MethodSource("invalidSignups")
    void invalidSignupShouldRerenderWithMessageAndCreateNothing(String email, String password,
            String expectedMessage, boolean passwordMayAppear) throws Exception {
        MvcResult result = signUp(email, password)
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andExpect(model().attributeHasErrors("signUpForm"))
                .andReturn();
        String html = body(result);

        assertThat(html).contains(expectedMessage);
        assertThat(countByEmail(UserAccount.normalizeEmail(email))).isZero();
        if (!passwordMayAppear) {
            assertThat(html).doesNotContain(password);
        }
        assertThat(singlePasswordInput(html)).doesNotContain("value=");
    }

    // ---- AC3: duplicate email ----

    @Test
    void duplicateEmailShouldShowGenericGlobalErrorAndKeepExistingAccount() throws Exception {
        String id = UUID.randomUUID().toString();
        String email = "jane.doe-" + id + "@example.com";
        signUp(email, RAW_PASSWORD).andExpect(status().isFound());
        String hashBefore = hashOf(email);

        MvcResult result = signUp(" JANE.doe-" + id + "@example.com", VALID_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"))
                .andExpect(model().attributeHasErrors("signUpForm"))
                .andReturn();

        BindingResult binding = (BindingResult) result.getModelAndView().getModel()
                .get(BindingResult.MODEL_KEY_PREFIX + "signUpForm");
        assertThat(binding).isNotNull();
        assertThat(binding.getGlobalError()).isNotNull();
        assertThat(binding.getGlobalError().getCode()).isEqualTo("signup.failed");
        assertThat(binding.hasFieldErrors("email")).isFalse();

        String html = body(result);
        assertThat(html).contains(FAILED_MESSAGE)
                .doesNotContain("already exists")
                .doesNotContain("already registered")
                .doesNotContain(VALID_PASSWORD);
        assertThat(singlePasswordInput(html)).doesNotContain("value=");

        assertThat(countByEmail(email)).isEqualTo(1);
        assertThat(hashOf(email)).isEqualTo(hashBefore);
    }

    // ---- AC4: CSRF ----

    @Test
    void signupWithoutCsrfShouldReturn403AndCreateNothing() throws Exception {
        String email = uniqueEmail("no-csrf");
        mockMvc.perform(post("/signup").session(session)
                        .param("email", email)
                        .param("password", VALID_PASSWORD))
                .andExpect(status().isForbidden());

        assertThat(countByEmail(email)).isZero();
    }

    @Test
    void signupWithInvalidCsrfShouldReturn403AndCreateNothing() throws Exception {
        String email = uniqueEmail("bad-csrf");
        mockMvc.perform(post("/signup").session(session).with(csrf().useInvalidToken())
                        .param("email", email)
                        .param("password", VALID_PASSWORD))
                .andExpect(status().isForbidden());

        assertThat(countByEmail(email)).isZero();
    }

    // ---- AC6: hidden entry point ----

    @Test
    void pagesShouldNotLinkToSignupOrLoginAndHeaderIsUnchanged() throws Exception {
        String products = page("/products");
        String cart = page("/cart");
        String signup = page("/signup");

        for (String html : List.of(products, cart, signup)) {
            assertThat(html).doesNotContain("href=\"/signup\"").doesNotContain("href=\"/login\"");
        }
        assertThat(products).contains("Cart (0)");
    }

    // ---- AC8: no secrets in the session ----

    @Test
    void sessionAfterSuccessfulSignupShouldNotContainPasswordOrHash() throws Exception {
        String email = uniqueEmail("session-ok");
        addBookToCart();
        signUp(email, RAW_PASSWORD).andExpect(status().isFound());
        String hash = hashOf(email);

        assertSessionHasNoSecrets(RAW_PASSWORD, hash);
    }

    @Test
    void sessionAfterInvalidSignupShouldNotContainPassword() throws Exception {
        addBookToCart();
        signUp("not-an-email", VALID_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(view().name("account/signup"));

        assertSessionHasNoSecrets(VALID_PASSWORD);
    }

    // ---- @InitBinder allow-list ----

    @Test
    void signupShouldIgnoreNonAllowListedParameters() throws Exception {
        String email = uniqueEmail("allow-list");
        mockMvc.perform(post("/signup").session(session).with(csrf())
                        .param("email", email)
                        .param("password", RAW_PASSWORD)
                        .param("passwordHash", "plain-injected")
                        .param("id", "999999")
                        .param("createdAt", "2000-01-01T00:00:00Z"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"));

        String hash = hashOf(email);
        assertThat(hash).startsWith("{bcrypt}").isNotEqualTo("plain-injected");
        assertThat(jdbc.queryForObject("select id from user_account where email = ?", Long.class, email))
                .isNotEqualTo(999999L);
    }
}
