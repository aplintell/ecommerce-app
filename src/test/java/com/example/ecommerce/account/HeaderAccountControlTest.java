package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ecommerce.support.HtmlTags;
import com.example.ecommerce.support.SeedData;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** The header's account control: Log in for guests, email and Log out when signed in (auth-03 AC11-AC14). */
@SpringBootTest
@AutoConfigureMockMvc
class HeaderAccountControlTest {

    private static final String GOOD_SECRET = "Zq9#x123";
    private static final String GUEST_LINK = "<a class=\"account-link\" href=\"/login\">Log in</a>";
    private static final String LOGOUT_ACTION = "action=\"/logout\"";
    private static final String SIGNED_IN = "Signed in as";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void guestHeaderShouldShowLogInAndNoLogOutForm() throws Exception {
        String html = mockMvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(GUEST_LINK)
                .doesNotContain(LOGOUT_ACTION)
                .doesNotContain(SIGNED_IN);
    }

    @Test
    void headerAfterLogoutShouldShowLogIn() throws Exception {
        String email = confirmedAccount("hdr-out", GOOD_SECRET);
        MockHttpSession session = new MockHttpSession();
        // A cart item, so logout starts a new session (CartPreservingLogoutHandler moves only the cart).
        mockMvc.perform(post("/cart/items").session(session).with(csrf())
                        .param("productId", String.valueOf(SeedData.idOf(jdbc, "ELEC-001")))
                        .param("quantity", "1"))
                .andExpect(status().isFound());
        mockMvc.perform(post("/login").session(session).with(csrf())
                        .param("email", email).param("password", GOOD_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"))
                .andExpect(authenticated().withUsername(email));

        MvcResult result = mockMvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(status().isFound())
                .andReturn();
        MockHttpSession next = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(next).as("a new session after logout").isNotNull();

        String html = mockMvc.perform(get("/products").session(next))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("class=\"account-link\" href=\"/login\"")
                .doesNotContain(SIGNED_IN);
    }

    @Test
    void signedInHeaderShouldShowTheEmailAndALogOutButton() throws Exception {
        String email = "hdr-" + UUID.randomUUID() + "@example.com";

        String html = mockMvc.perform(get("/products").with(user(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertSignedInHeader(html, email);
    }

    @Test
    void notFoundPageShouldShowTheSignedInHeader() throws Exception {
        String email = "hdr-" + UUID.randomUUID() + "@example.com";

        String html = mockMvc.perform(get("/products/999999999").with(user(email)))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertSignedInHeader(html, email);
    }

    @Test
    void headerAndLoginPageShouldNeverLinkToSignUp() throws Exception {
        String email = "hdr-" + UUID.randomUUID() + "@example.com";

        String products = mockMvc.perform(get("/products").with(user(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String login = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(products).as("signed-in /products (A9 of the roadmap)").doesNotContain("href=\"/signup");
        assertThat(login).as("/login (A9 of the roadmap)").doesNotContain("href=\"/signup");
    }

    @Test
    void confirmedPageShouldLinkToLogIn() throws Exception {
        String html = mockMvc.perform(get("/signup/confirmed"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<a class=\"button primary\" href=\"/login\">Log in</a>");
    }

    private static void assertSignedInHeader(String html, String email) {
        assertThat(html).contains(SIGNED_IN + " <strong>" + email + "</strong>")
                .contains(LOGOUT_ACTION)
                .contains("<button type=\"submit\" class=\"account-logout\">Log out</button>")
                .doesNotContain("href=\"/login\"");
        int start = html.indexOf(LOGOUT_ACTION);
        String logoutForm = html.substring(html.lastIndexOf("<form", start), html.indexOf("</form>", start));
        assertThat(logoutForm).as("the logout form").contains("method=\"post\"");
        assertThat(HtmlTags.inputTag(logoutForm, "_csrf")).as("the logout form's CSRF input")
                .contains("type=\"hidden\"");
    }

    // a confirmed account, inserted directly; returns its normalised email
    private String confirmedAccount(String prefix, String secret) {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        jdbc.update("INSERT INTO user_account (email, password_hash, created_at) VALUES (?, ?, ?)",
                email, passwordEncoder.encode(secret), LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC));
        return email;
    }
}
