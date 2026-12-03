package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ecommerce.support.HtmlTags;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.NotSerializableException;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.WebDataBinder;

/** Security and edge checks of the sign-up flow: CSRF, no credentials kept, binder rules, toString (AC11, AC12). */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SignUpSecurityTest {

    private static final String GOOD_SECRET = "Zq9#x123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PendingRegistrationRepository repository;

    @Test
    void signUpWithoutCsrfShouldBeForbiddenAndStoreNothing() throws Exception {
        String email = "csrf-" + UUID.randomUUID() + "@example.com";

        mockMvc.perform(post("/signup").param("email", email).param("password", GOOD_SECRET))
                .andExpect(status().isForbidden());

        assertThat(repository.findByEmailOrderByIdAsc(email)).isEmpty();
    }

    @Test
    void signUpShouldKeepCredentialsOutOfTheSessionAndLogs(CapturedOutput output) throws Exception {
        String uuid = UUID.randomUUID().toString();
        String email = "sess-" + uuid + "@example.com";
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(post("/signup").session(session).with(csrf())
                .param("email", email).param("password", GOOD_SECRET))
                .andExpect(status().isFound());

        assertThat(repository.findByEmailOrderByIdAsc(email)).hasSize(1);
        assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
        String dump = sessionDump(session);
        assertThat(dump).doesNotContain(GOOD_SECRET).doesNotContain(uuid);
        assertThat(output.getAll()).doesNotContain(GOOD_SECRET).doesNotContain(uuid);
    }

    @Test
    void binderShouldAllowOnlyEmailAndPasswordAndTrimOnlyTheEmail() {
        SignUpForm form = new SignUpForm();
        WebDataBinder binder = new WebDataBinder(form, "signUpForm");
        new AccountController(Mockito.mock(SignUpService.class)).initBinder(binder);

        assertThat(binder.getAllowedFields()).containsExactlyInAnyOrder("email", "password");
        binder.bind(new MutablePropertyValues(Map.of("email", "  a@b.com ", "password", " Zq9#x123 ")));

        assertThat(form.getEmail()).isEqualTo("a@b.com");
        assertThat(form.getPassword()).isEqualTo(" Zq9#x123 ");
    }

    @Test
    void signUpFormToStringShouldHideTheEmailAndPassword() {
        String uuid = UUID.randomUUID().toString();
        String email = "toString-" + uuid + "@example.com";
        String secret = "Ts9#" + uuid.substring(0, 8);
        SignUpForm form = new SignUpForm();
        form.setEmail(email);
        form.setPassword(secret);

        assertThat(form.toString()).isEqualTo("SignUpForm[email=***, password=***]")
                .doesNotContain(email)
                .doesNotContain(secret);
        assertThat(new SignUpForm().toString()).isEqualTo("SignUpForm[email=none, password=***]");
    }

    @Test
    void signUpShouldNotBeLinkedFromTheShop() throws Exception {
        String products = mockMvc.perform(get("/products")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String cart = mockMvc.perform(get("/cart")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(products).doesNotContain("href=\"/signup");
        assertThat(cart).doesNotContain("href=\"/signup");
    }

    @Test
    void signUpLabelsShouldEachPointToExactlyOneRenderedElement() throws Exception {
        String html = mockMvc.perform(get("/signup")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String field : new String[] {"email", "password"}) {
            assertThat(html).contains("for=\"" + field + "\"");
            assertThat(count(html, " id=\"" + field + "\"")).as("elements with id " + field).isEqualTo(1);
            assertThat(HtmlTags.inputTag(html, field)).contains("id=\"" + field + "\"");
        }
    }

    private static int count(String text, String part) {
        int count = 0;
        int from = text.indexOf(part);
        while (from >= 0) {
            count++;
            from = text.indexOf(part, from + part.length());
        }
        return count;
    }

    /** Names, string values and serialised bytes of every session attribute. */
    private static String sessionDump(MockHttpSession session) throws IOException {
        StringBuilder dump = new StringBuilder();
        for (String name : Collections.list(session.getAttributeNames())) {
            Object value = session.getAttribute(name);
            dump.append(name).append(String.valueOf(value));
            if (value instanceof Serializable) {
                try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                    out.writeObject(value);
                    out.flush();
                    dump.append(new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1));
                } catch (NotSerializableException e) {
                    dump.append("<not serializable>");
                }
            }
        }
        return dump.toString();
    }
}
