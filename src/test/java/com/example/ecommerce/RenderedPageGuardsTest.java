package com.example.ecommerce;

import static com.example.ecommerce.support.HtmlTags.attribute;
import static com.example.ecommerce.support.HtmlTags.formControlTags;
import static com.example.ecommerce.support.HtmlTags.inputTag;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_METHOD;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.ecommerce.support.SeedData;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Rendered-page guards for what the Sonar exclusions e1-e3 in {@code pom.xml} hide from the Web rules:
 * page titles (e1), cart input labels (e2) and the checkout autocomplete tokens (e3).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/sql/restore-stock.sql", executionPhase = BEFORE_TEST_METHOD)
class RenderedPageGuardsTest {

    private static final Pattern TITLE = Pattern.compile("<title>([^<]*+)</title>");
    private static final Pattern LABEL_TAG = Pattern.compile("<label\\b[^>]*+>");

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

    /** e1: the title comes from the layout head fragment, which Web:PageWithoutTitleCheck cannot follow. */
    @Test
    void everyPageShouldRenderExactlyOneNonEmptyTitle() throws Exception {
        addLaptopToCart();
        Map<String, List<String>> titles = new LinkedHashMap<>();
        titles.put("product list", titlesOf(page(get("/products"), status().isOk())));
        titles.put("product detail", titlesOf(page(get("/products/{id}", laptopId), status().isOk())));
        titles.put("cart", titlesOf(page(get("/cart").session(session), status().isOk())));
        titles.put("checkout", titlesOf(page(get("/checkout").session(session), status().isOk())));
        titles.put("404", titlesOf(page(get("/products/abc"), status().isNotFound())));

        String confirmationUrl = mockMvc.perform(validCheckoutPost())
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("/orders/*/confirmation"))
                .andReturn().getResponse().getRedirectedUrl();
        titles.put("order confirmation", titlesOf(page(get(confirmationUrl).session(session), status().isOk())));

        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("product list", List.of("Products | Shop"));
        expected.put("product detail", List.of("Aurora 4K Laptop | Shop"));
        expected.put("cart", List.of("Your cart | Shop"));
        expected.put("checkout", List.of("Checkout | Shop"));
        expected.put("404", List.of("Not found | Shop"));
        expected.put("order confirmation", List.of("Order confirmation | Shop"));
        assertThat(titles).as("rendered <title> elements per page").containsExactlyEntriesOf(expected);
    }

    /** e3: the checkout fields keep their autocomplete tokens; the CVV stays masked with cc-csc. */
    @Test
    void checkoutFieldsShouldRenderTheirExactAutocompleteTokens() throws Exception {
        addLaptopToCart();
        String html = page(get("/checkout").session(session), status().isOk());
        String form = html.substring(html.indexOf("<form class=\"checkout-form\""));
        form = form.substring(0, form.indexOf("</form>"));

        List<String> names = new ArrayList<>();
        Map<String, String> autocomplete = new HashMap<>();
        for (String tag : formControlTags(form)) {
            if (!"hidden".equals(attribute(tag, "type"))) {
                names.add(attribute(tag, "name"));
                autocomplete.put(attribute(tag, "name"), attribute(tag, "autocomplete"));
            }
        }

        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("fullName", "name");
        expected.put("email", "email");
        expected.put("addressLine1", "address-line1");
        expected.put("addressLine2", "address-line2");
        expected.put("city", "address-level2");
        expected.put("postalCode", "postal-code");
        expected.put("country", "country-name");
        expected.put("cardholderName", "cc-name");
        expected.put("cardNumber", "cc-number");
        expected.put("expiryMonth", "cc-exp-month");
        expected.put("expiryYear", "cc-exp-year");
        expected.put("cvv", "cc-csc");
        assertThat(names).as("names of visible checkout fields").doesNotHaveDuplicates();
        assertThat(autocomplete).as("autocomplete per visible checkout field")
                .containsExactlyInAnyOrderEntriesOf(expected);
        assertThat(inputTag(form, "cvv")).as("CVV input").contains(" type=\"password\"");
    }

    /** e2: the cart's per-line th:id / th:for pair, which Web:InputWithoutLabelCheck cannot evaluate. */
    @Test
    void cartPageVisibleInputsShouldEachHaveALabelPointingToTheirId() throws Exception {
        addLaptopToCart();
        String html = page(get("/cart").session(session), status().isOk());
        String main = html.substring(html.indexOf("<main"), html.indexOf("</main>"));

        Set<String> labelTargets = new HashSet<>();
        Matcher labels = LABEL_TAG.matcher(main);
        while (labels.find()) {
            labelTargets.add(attribute(labels.group(), "for"));
        }
        List<String> visibleInputs = new ArrayList<>();
        List<String> unlabelled = new ArrayList<>();
        for (String tag : formControlTags(main)) {
            String type = attribute(tag, "type");
            if (!"hidden".equals(type) && !"submit".equals(type)) {
                visibleInputs.add(tag);
                String id = attribute(tag, "id");
                if (id == null || !labelTargets.contains(id)) {
                    unlabelled.add(tag);
                }
            }
        }

        assertThat(visibleInputs).as("visible cart inputs")
                .anySatisfy(tag -> assertThat(tag).contains(" id=\"qty-" + laptopId + "\""));
        assertThat(unlabelled).as("visible cart inputs without a <label for> pointing to their id").isEmpty();
    }

    private void addLaptopToCart() throws Exception {
        mockMvc.perform(post("/cart/items").session(session).with(csrf())
                        .param("productId", String.valueOf(laptopId))
                        .param("quantity", "1"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/cart"));
    }

    private MockHttpServletRequestBuilder validCheckoutPost() {
        return post("/checkout").session(session).with(csrf())
                .param("fullName", "Jane Doe")
                .param("email", "jane@example.com")
                .param("addressLine1", "1 Main Street")
                .param("addressLine2", "Apt 2")
                .param("city", "Springfield")
                .param("postalCode", "12345")
                .param("country", "United States")
                .param("cardholderName", "Jane Doe")
                .param("cardNumber", "4242 4242 4242 4242")
                .param("expiryMonth", "12")
                .param("expiryYear", String.valueOf(Year.now().getValue() + 2))
                .param("cvv", "737");
    }

    private String page(MockHttpServletRequestBuilder request, ResultMatcher expectedStatus) throws Exception {
        MvcResult result = mockMvc.perform(request).andExpect(expectedStatus).andReturn();
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static List<String> titlesOf(String html) {
        List<String> titles = new ArrayList<>();
        Matcher title = TITLE.matcher(html);
        while (title.find()) {
            titles.add(title.group(1).strip());
        }
        return titles;
    }
}
