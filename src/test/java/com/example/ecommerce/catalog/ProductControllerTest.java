package com.example.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.ecommerce.support.SeedData;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class ProductControllerTest {

    private static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*+>");
    private static final Pattern HREF_ATTR = Pattern.compile("\\bhref=\"([^\"]*+)\"");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String body(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void rootShouldRedirectToProducts() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/products"));
    }

    @Test
    void listShouldShowFirstTwelveActiveProductsSortedByName() throws Exception {
        String html = body(get("/products"));

        assertThat(html).contains("100% Cotton Tea Towel", "Aurora 4K Laptop", "Merino Wool Sweater");
        // 13th product and later are on page 2.
        assertThat(html).doesNotContain("Mystery at Harbor Point", "Wireless Ergonomic Mouse");
        assertThat(html).doesNotContain("Discontinued Denim Jacket");
        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(12);
        assertThat(html.indexOf("Aurora 4K Laptop")).isLessThan(html.indexOf("Bamboo Cutting Board"));
        assertThat(html.indexOf("Bamboo Cutting Board")).isLessThan(html.indexOf("Merino Wool Sweater"));
    }

    @Test
    void listShouldRenderExactMoneyFormatImageCategoryStockAndDetailLink() throws Exception {
        String html = body(get("/products"));
        long laptopId = SeedData.idOf(jdbc, "ELEC-001");

        assertThat(html).contains("$1,234.56");
        assertThat(html).contains("/images/products/placeholder.svg");
        assertThat(html).contains("href=\"/products/" + laptopId + "\"");
        assertThat(html).contains(">Electronics<", ">Books<", ">Home &amp; Kitchen<");
        assertThat(html).contains("In stock");
        assertThat(html).contains("Page 1 of 2");
    }

    @Test
    void listShouldShowOutOfStockLabel() throws Exception {
        String html = body(get("/products").param("q", "poetry"));

        assertThat(html).contains("Rare Poetry Collection", "Out of stock", "$9.99");
    }

    @Test
    void categoryFilterShouldShowOnlyThatCategoryAndHighlightIt() throws Exception {
        String html = body(get("/products").param("category", "electronics"));

        assertThat(html).contains("Aurora 4K Laptop", "Studio Monitor Headphones", "USB-C Charging Hub");
        assertThat(html).doesNotContain("Clean Architecture Handbook", "Cast Iron Skillet", "Merino Wool Sweater");

        Matcher nav = Pattern.compile("<a[^>]*>Electronics</a>").matcher(html);
        assertThat(nav.find()).as("Electronics nav link present").isTrue();
        assertThat(nav.group()).contains("active").contains("aria-current=\"page\"");

        Matcher books = Pattern.compile("<a[^>]*>Books</a>").matcher(html);
        assertThat(books.find()).isTrue();
        assertThat(books.group()).doesNotContain("active");
    }

    @Test
    void unknownCategoryShouldShowNoProductsFoundWith200() throws Exception {
        String html = body(get("/products").param("category", "no-such-thing"));

        assertThat(html).contains("No products found");
        assertThat(html).doesNotContain("class=\"product-card\"");
    }

    @Test
    void searchShouldMatchNameCaseInsensitivelyAndKeepTerm() throws Exception {
        String html = body(get("/products").param("q", "LAPTOP"));

        assertThat(html).contains("Aurora 4K Laptop");
        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(1);
        assertThat(html).containsPattern("<input[^>]*name=\"q\"[^>]*value=\"LAPTOP\"");
    }

    @Test
    void searchShouldMatchDescription() throws Exception {
        String html = body(get("/products").param("q", "stovetop"));

        assertThat(html).contains("Cast Iron Skillet");
        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(1);
    }

    @Test
    void searchWithPercentShouldMatchLiterally() throws Exception {
        String html = body(get("/products").param("q", "%"));

        assertThat(html).contains("100% Cotton Tea Towel");
        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(1);
    }

    @Test
    void searchWithUnderscoreShouldMatchLiterally() throws Exception {
        String html = body(get("/products").param("q", "_"));

        assertThat(html).contains("No products found");
    }

    @Test
    void searchAndCategoryShouldCombine() throws Exception {
        String html = body(get("/products").param("q", "cotton").param("category", "clothing"));

        assertThat(html).contains("Organic Cotton T-Shirt");
        assertThat(html).doesNotContain("100% Cotton Tea Towel");
        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(1);
    }

    @Test
    void blankSearchShouldBeIgnored() throws Exception {
        String html = body(get("/products").param("q", "   "));

        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(12);
        assertThat(html).contains("Page 1 of 2");
    }

    @Test
    void pageOneShouldShowSecondPage() throws Exception {
        String html = body(get("/products").param("page", "1"));

        assertThat(html).contains("Mystery at Harbor Point", "Wireless Ergonomic Mouse");
        assertThat(html).doesNotContain("Aurora 4K Laptop");
        assertThat(countOccurrences(html, "class=\"product-card\"")).isEqualTo(7);
        assertThat(html).contains("Page 2 of 2");
    }

    @Test
    void paginationLinksShouldKeepSearchTerm() throws Exception {
        // "e" matches more than 12 active products.
        String html = body(get("/products").param("q", "e"));

        assertThat(hrefOfLink(html, "Next")).contains("q=e").contains("page=1");

        String page2 = body(get("/products").param("q", "e").param("page", "1"));
        assertThat(hrefOfLink(page2, "&laquo; Previous")).contains("q=e").contains("page=0");
    }

    @Test
    void pageLinksShouldKeepCategoryAndSearchTerm() throws Exception {
        // Page beyond the last: empty result with a link back to page 0 that keeps q and category.
        String html = body(get("/products").param("q", "o").param("category", "electronics").param("page", "5"));

        assertThat(html).contains("No products found");
        assertThat(hrefOfLink(html, "Back to first page")).contains("q=o").contains("category=electronics").contains("page=0");
    }

    @Test
    void nonNumericPageShouldFallBackToFirstPage() throws Exception {
        String html = body(get("/products").param("page", "abc"));

        assertThat(html).contains("Aurora 4K Laptop").doesNotContain("Wireless Ergonomic Mouse");
        assertThat(html).contains("Page 1 of 2");
    }

    @Test
    void negativePageShouldFallBackToFirstPage() throws Exception {
        String html = body(get("/products").param("page", "-1"));

        assertThat(html).contains("Aurora 4K Laptop").doesNotContain("Wireless Ergonomic Mouse");
        assertThat(html).contains("Page 1 of 2");
    }

    @Test
    void detailShouldShowProductWithAddToCartForm() throws Exception {
        long id = SeedData.idOf(jdbc, "ELEC-001");

        MvcResult result = mockMvc.perform(get("/products/{id}", id))
                .andExpect(status().isOk())
                .andExpect(view().name("products/detail"))
                .andReturn();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Aurora 4K Laptop", "4K display", "$1,234.56", "Electronics", "In stock");
        assertThat(html).containsPattern("<form[^>]*action=\"/cart/items\"[^>]*method=\"post\"");
        assertThat(html).contains("name=\"_csrf\"");
        assertThat(inputTag(html, "quantity")).contains("value=\"1\"").contains("min=\"1\"");
        assertThat(html).containsPattern("<input[^>]*name=\"productId\"[^>]*value=\"" + id + "\"");
        assertThat(html).containsPattern("<button type=\"submit\">Add to cart</button>");
    }

    @Test
    void outOfStockDetailShouldShowDisabledButton() throws Exception {
        long id = SeedData.idOf(jdbc, "BOOK-OOS");

        String html = body(get("/products/{id}", id));

        assertThat(html).contains("Rare Poetry Collection");
        Matcher button = Pattern.compile("<button[^>]*>Out of stock</button>").matcher(html);
        assertThat(button.find()).as("out-of-stock button").isTrue();
        assertThat(button.group()).contains("disabled");
        assertThat(html).doesNotContain(">Add to cart</button>");
    }

    @Test
    void unknownProductShouldReturn404Page() throws Exception {
        assertNotFound("/products/999999");
    }

    @Test
    void inactiveProductShouldReturn404Page() throws Exception {
        assertNotFound("/products/" + SeedData.idOf(jdbc, "CLOTH-OFF"));
    }

    @Test
    void nonNumericProductIdShouldReturn404Page() throws Exception {
        assertNotFound("/products/abc");
    }

    private void assertNotFound(String url) throws Exception {
        MvcResult result = mockMvc.perform(get(url))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"))
                .andReturn();
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("Not found");
    }

    /** href of the first link whose text starts with {@code text} (linear possessive patterns, java:S8786). */
    private static String hrefOfLink(String html, String text) {
        Matcher link = Pattern.compile("<a\\b([^>]*+)>" + Pattern.quote(text)).matcher(html);
        assertThat(link.find()).as("link %s present", text).isTrue();
        Matcher href = HREF_ATTR.matcher(link.group(1));
        assertThat(href.find()).as("href of link %s", text).isTrue();
        return href.group(1);
    }

    /** First rendered input with the given name (linear possessive pattern, java:S8786). */
    private static String inputTag(String html, String name) {
        Matcher input = INPUT_TAG.matcher(html);
        while (input.find()) {
            if (input.group().contains("name=\"" + name + "\"")) {
                return input.group();
            }
        }
        throw new AssertionError("input " + name + " not rendered");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
