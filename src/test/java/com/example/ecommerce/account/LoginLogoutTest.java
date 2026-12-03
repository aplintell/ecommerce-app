package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.example.ecommerce.cart.Cart;
import com.example.ecommerce.order.PlacedOrders;
import com.example.ecommerce.support.HtmlTags;
import com.example.ecommerce.support.SeedData;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.WebAttributes;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Session login and POST-only logout that keeps the cart (auth-03 AC3-AC5, AC7-AC10). */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class LoginLogoutTest {

    private static final String GOOD_SECRET = "Zq9#x123";
    private static final String CART_ATTRIBUTE = "scopedTarget.cart";
    private static final String PLACED_ORDERS_ATTRIBUTE = "scopedTarget.placedOrders";
    private static final Pattern TITLE = Pattern.compile("<title>([^<]*+)</title>");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SignUpService signUpService;

    /** Fresh session per test; shared by all requests within one test. */
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        session = new MockHttpSession();
    }

    @Test
    void loginPageShouldShowTheFormAndTheConfirmationNote() throws Exception {
        String html = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(view().name("account/login"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        Matcher title = TITLE.matcher(html);
        assertThat(title.find()).as("a title is rendered").isTrue();
        assertThat(title.group(1)).isEqualTo("Log in | Shop");
        assertThat(title.find()).as("exactly one title").isFalse();
        assertThat(html).contains("<h1>Log in</h1>")
                .contains("action=\"/login\"")
                .contains("method=\"post\"")
                .contains("<label for=\"email\">Email</label>")
                .contains("<input type=\"email\" id=\"email\" name=\"email\" autocomplete=\"email\" required>")
                .contains("<label for=\"password\">Password</label>")
                .contains("<input type=\"password\" id=\"password\" name=\"password\" autocomplete=\"current-password\" required>")
                .contains("<button type=\"submit\" class=\"button primary\">Log in</button>")
                .contains("<p class=\"muted\">New accounts can log in after the email address is confirmed."
                        + " Use the link in the confirmation email.</p>")
                .doesNotContain("href=\"/signup")
                .doesNotContain("resend");
        assertThat(HtmlTags.inputTag(html, "_csrf")).contains("type=\"hidden\"");
    }

    @Test
    void validLoginShouldChangeTheSessionIdKeepTheCartAndGoToProducts() throws Exception {
        String email = confirmedAccount("login", GOOD_SECRET);
        addCartItem();
        String idBefore = session.getId();

        // A browser sends its JSESSIONID cookie; spring-test 7.0.10 needs the requested id set for that (Gotchas, v5).
        mockMvc.perform(post("/login").session(session).with(csrf())
                        .with(request -> {
                            request.setRequestedSessionId(idBefore);
                            return request;
                        })
                        .param("email", "  " + email.toUpperCase(Locale.ROOT) + " ")
                        .param("password", GOOD_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"))
                .andExpect(authenticated().withUsername(email));

        assertThat(session.getId()).as("session fixation protection").isNotEqualTo(idBefore);
        assertThat(cartLines(session)).as("cart kept on login").isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "pending", "wrong"})
    void failedLoginShouldBeGenericAndStoreNothing(String kind, CapturedOutput output) throws Exception {
        String uuid = UUID.randomUUID().toString();
        String typedSecret = "Ty9#" + uuid.substring(0, 8);
        String email = failureFor(kind, uuid, typedSecret);

        mockMvc.perform(post("/login").session(session).with(csrf())
                        .param("email", email).param("password", typedSecret))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"))
                .andExpect(unauthenticated());

        assertThat(session.getAttribute(WebAttributes.AUTHENTICATION_EXCEPTION))
                .as("no per-cause exception in the session").isNull();
        assertThat(output.getAll()).as("captured output").doesNotContain(email).doesNotContain(typedSecret);
    }

    @Test
    void loginErrorPageShouldShowOnlyTheGenericMessage() throws Exception {
        String email = "err-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/login").session(session).with(csrf())
                .param("email", email).param("password", GOOD_SECRET));

        String html = mockMvc.perform(get("/login").param("error", "").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<p class=\"flash flash-error\" role=\"alert\">Invalid email or password.</p>")
                .doesNotContain("@example.com");
    }

    @Test
    void loginShouldIgnoreRedirectTargetsFromTheRequest() throws Exception {
        String email = confirmedAccount("target", GOOD_SECRET);
        String evil = "https://evil.example/";

        mockMvc.perform(post("/login").queryParam("continue", evil).session(session).with(csrf())
                        .param("redirect", evil)
                        .param("targetUrl", evil)
                        .header("Referer", evil)
                        .param("email", email)
                        .param("password", GOOD_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"));
    }

    @Test
    void loginWithoutCsrfShouldBeForbidden() throws Exception {
        String email = confirmedAccount("csrf", GOOD_SECRET);

        mockMvc.perform(post("/login").session(session).param("email", email).param("password", GOOD_SECRET))
                .andExpect(status().isForbidden())
                .andExpect(unauthenticated());

        assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT")).as("no security context stored").isNull();
    }

    @Test
    void logoutShouldStartANewSessionKeepTheCartAndDropPlacedOrders() throws Exception {
        String email = confirmedAccount("logout", GOOD_SECRET);
        addCartItem();
        logIn(email);
        PlacedOrders placedOrders = new PlacedOrders();
        placedOrders.add("ORD-TEST-1");
        session.setAttribute(PLACED_ORDERS_ATTRIBUTE, placedOrders);
        String idBefore = session.getId();

        MvcResult result = mockMvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?logout"))
                .andReturn();

        assertThat(session.isInvalid()).as("old session invalidated").isTrue();
        MockHttpSession next = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(next).as("a new session after logout").isNotNull();
        assertThat(next.getId()).isNotEqualTo(idBefore);
        assertThat(cartLines(next)).as("cart kept on logout").isEqualTo(1);
        assertThat(next.getAttribute(PLACED_ORDERS_ATTRIBUTE)).as("placed orders dropped").isNull();
        mockMvc.perform(get("/products").session(next))
                .andExpect(status().isOk())
                .andExpect(unauthenticated());
    }

    @Test
    void logoutWithoutACartShouldLeaveNoSessionAndAGuest() throws Exception {
        String email = confirmedAccount("nocart", GOOD_SECRET);
        logIn(email);
        assertThat(session.getAttribute(CART_ATTRIBUTE)).as("no cart before logout").isNull();

        MvcResult result = mockMvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?logout"))
                .andReturn();

        assertThat(session.isInvalid()).as("old session invalidated").isTrue();
        assertThat(result.getRequest().getSession(false)).as("nothing to carry over, so no new session").isNull();
        mockMvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(unauthenticated());
    }

    @Test
    void logoutWithoutCsrfShouldBeForbiddenAndKeepTheUserLoggedIn() throws Exception {
        String email = confirmedAccount("nocsrf", GOOD_SECRET);
        logIn(email);

        mockMvc.perform(post("/logout").session(session))
                .andExpect(status().isForbidden());

        assertThat(session.isInvalid()).isFalse();
        mockMvc.perform(get("/products").session(session))
                .andExpect(authenticated().withUsername(email));
    }

    @Test
    void getLogoutShouldBeNotFoundAndKeepTheUserLoggedIn() throws Exception {
        String email = confirmedAccount("getout", GOOD_SECRET);
        logIn(email);

        mockMvc.perform(get("/logout").session(session))
                .andExpect(status().isNotFound());

        assertThat(session.isInvalid()).isFalse();
        mockMvc.perform(get("/products").session(session))
                .andExpect(authenticated().withUsername(email));
    }

    @Test
    void loggedOutPageShouldShowTheMessage() throws Exception {
        String html = mockMvc.perform(get("/login").param("logout", ""))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<p class=\"flash flash-success\" role=\"status\">You have been logged out.</p>");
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

    private void logIn(String email) throws Exception {
        mockMvc.perform(post("/login").session(session).with(csrf())
                        .param("email", email).param("password", GOOD_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"))
                .andExpect(authenticated().withUsername(email));
    }

    private void addCartItem() throws Exception {
        mockMvc.perform(post("/cart/items").session(session).with(csrf())
                        .param("productId", String.valueOf(SeedData.idOf(jdbc, "ELEC-001")))
                        .param("quantity", "1"))
                .andExpect(status().isFound());
    }

    private static int cartLines(MockHttpSession target) {
        Object cart = target.getAttribute(CART_ATTRIBUTE);
        assertThat(cart).as(CART_ATTRIBUTE).isInstanceOf(Cart.class);
        return ((Cart) cart).lines().size();
    }

    // a confirmed account, inserted directly; returns its normalised email
    private String confirmedAccount(String prefix, String secret) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                email, passwordEncoder.encode(secret), LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
        return email;
    }
}
