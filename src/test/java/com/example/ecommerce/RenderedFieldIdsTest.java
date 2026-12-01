package com.example.ecommerce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.ecommerce.support.SeedData;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Rendered pages: every label points to exactly one element with that id.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RenderedFieldIdsTest {

    private static final List<String> CHECKOUT_FIELDS = List.of(
            "fullName", "email", "addressLine1", "addressLine2", "city",
            "postalCode", "country", "cardholderName", "expiryMonth", "expiryYear",
            "cardNumber", "cvv");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private MockHttpSession session;
    private long laptopId;

    @BeforeEach
    void setUp() {
        session = new MockHttpSession();
        laptopId = SeedData.idOf(jdbc, "ELEC-001");
    }

    @Test
    void checkoutFormLabelsShouldEachPointToExactlyOneRenderedElement() throws Exception {
        addLaptopToCart();

        String html = body(mockMvc.perform(get("/checkout").session(session))
                .andExpect(status().isOk())
                .andReturn());

        SoftAssertions.assertSoftly(softly -> {
            for (String field : CHECKOUT_FIELDS) {
                softly.assertThat(html)
                        .as("label and name for %s", field)
                        .contains("for=\"" + field + "\"", "name=\"" + field + "\"");
                softly.assertThat(countIds(html, field))
                        .as("elements with id %s", field)
                        .isEqualTo(1);
            }
        });
    }

    @Test
    void productDetailQuantityLabelShouldPointToExactlyOneRenderedElement() throws Exception {
        String html = body(mockMvc.perform(get("/products/{id}", laptopId))
                .andExpect(status().isOk())
                .andReturn());

        assertThat(html).contains("for=\"quantity\"", "name=\"quantity\"");
        assertThat(countIds(html, "quantity")).as("elements with id quantity").isEqualTo(1);
    }

    @Test
    void cartQuantityLabelShouldPointToItsRenderedInput() throws Exception {
        addLaptopToCart();

        String html = body(mockMvc.perform(get("/cart").session(session))
                .andExpect(status().isOk())
                .andReturn());

        String id = "qty-" + laptopId;
        assertThat(html).contains("for=\"" + id + "\"");
        assertThat(countIds(html, id)).as("elements with id %s", id).isEqualTo(1);
    }

    private void addLaptopToCart() throws Exception {
        mockMvc.perform(post("/cart/items").session(session).with(csrf())
                        .param("productId", String.valueOf(laptopId))
                        .param("quantity", "1"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/cart"));
    }

    /** Number of elements carrying exactly this id (the pattern depends on {@code id}, so it is not a constant). */
    private static int countIds(String html, String id) {
        Matcher matcher = Pattern.compile("\\sid=\"" + Pattern.quote(id) + "\"").matcher(html);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
