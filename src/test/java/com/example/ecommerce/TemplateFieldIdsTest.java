package com.example.ecommerce;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.ecommerce.support.CheckoutFields;
import com.example.ecommerce.support.HtmlTags;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class TemplateFieldIdsTest {

    /** {@code th:field="*{path}"}, where the path may be nested or indexed ({@code address.city}, {@code a[0].b}). */
    private static final Pattern TH_FIELD = Pattern.compile("th:field=\"\\*\\{([\\w.\\[\\]]++)}\"");

    @Test
    void checkoutFormFieldInputsShouldHaveLiteralIdsMatchingTheirLabels() throws IOException {
        String template = read("templates/checkout/form.html");

        SoftAssertions.assertSoftly(softly -> {
            for (String field : CheckoutFields.BOUND) {
                assertFieldHasLiteralIdAndLabel(softly, template, field);
            }
        });
    }

    @Test
    void productDetailQuantityInputShouldHaveLiteralIdMatchingItsLabel() throws IOException {
        String template = read("templates/products/detail.html");

        SoftAssertions.assertSoftly(softly -> assertFieldHasLiteralIdAndLabel(softly, template, "quantity"));
    }

    @Test
    void noTemplateShouldHaveAVisibleThFieldInputWithoutLiteralId() throws IOException {
        Resource[] templates = new PathMatchingResourcePatternResolver()
                .getResources("classpath:templates/**/*.html");
        List<String> offenders = new ArrayList<>();

        for (Resource resource : templates) {
            for (String field : fieldsWithoutLiteralId(resource.getContentAsString(StandardCharsets.UTF_8))) {
                offenders.add(resource.getFilename() + ":" + field);
            }
        }

        assertThat(templates).as("scanned templates").isNotEmpty();
        assertThat(offenders).as("visible th:field controls without a literal id").isEmpty();
    }

    @Test
    void guardShouldReportThFieldAfterAGreaterThanInsideAnAttributeValue() {
        String html = "<form>\n<input type=\"text\" th:if=\"${1 > 0}\" th:field=\"*{fullName}\">\n</form>";

        assertThat(fieldsWithoutLiteralId(html)).containsExactly("fullName");
    }

    @Test
    void guardShouldReportNestedAndIndexedFieldPaths() {
        String html = "<input type=\"text\" th:field=\"*{address.city}\">"
                + "<input type=\"number\" th:field=\"*{items[0].quantity}\" id=\"quantity\">";

        assertThat(fieldsWithoutLiteralId(html)).containsExactly("address.city", "items[0].quantity");
    }

    @Test
    void guardShouldReportSelectAndTextareaWithoutLiteralId() {
        String html = "<select th:if=\"${countries.size() > 1}\" th:field=\"*{country}\">\n"
                + "  <option value=\"US\">US</option>\n</select>\n"
                + "<textarea th:field=\"*{notes}\" th:id=\"${'n-' + x}\"></textarea>";

        assertThat(fieldsWithoutLiteralId(html)).containsExactly("country", "notes");
    }

    @Test
    void guardShouldAcceptLiteralIdsAndIgnoreHiddenInputs() {
        String html = "<input type=\"text\" th:if=\"${a > b}\"\n       id=\"fullName\" th:field=\"*{fullName}\">"
                + "<select id=\"address.country\" th:field=\"*{address.country}\"></select>"
                + "<textarea th:field=\"*{notes}\" id=\"notes\"></textarea>"
                + "<input type=\"hidden\" th:field=\"*{token}\">";

        assertThat(fieldsWithoutLiteralId(html)).isEmpty();
    }

    /**
     * Field paths of visible {@code input}/{@code select}/{@code textarea} controls bound with {@code th:field}
     * that carry no literal {@code id} equal to the field path (Thymeleaf would otherwise generate an id the
     * template's {@code <label for>} cannot rely on).
     */
    static List<String> fieldsWithoutLiteralId(String html) {
        List<String> offenders = new ArrayList<>();
        for (String tag : HtmlTags.formControlTags(html)) {
            Matcher field = TH_FIELD.matcher(tag);
            if (field.find() && !"hidden".equals(HtmlTags.attribute(tag, "type"))
                    && !field.group(1).equals(HtmlTags.attribute(tag, "id"))) {
                offenders.add(field.group(1));
            }
        }
        return offenders;
    }

    private static void assertFieldHasLiteralIdAndLabel(SoftAssertions softly, String template, String field) {
        softly.assertThat(tagsWithThField(template, field))
                .as("form control with th:field for %s", field)
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains(" id=\"" + field + "\"");
        softly.assertThat(template)
                .as("label for %s", field)
                .contains("<label for=\"" + field + "\">");
    }

    private static List<String> tagsWithThField(String template, String field) {
        String thField = "th:field=\"*{" + field + "}\"";
        return HtmlTags.formControlTags(template).stream()
                .filter(tag -> tag.contains(thField))
                .toList();
    }

    private static String read(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }
}
