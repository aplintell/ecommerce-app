package com.example.ecommerce;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class TemplateFieldIdsTest {

    private static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*+>");

    private static final Pattern TH_FIELD = Pattern.compile("th:field=\"\\*\\{(\\w++)}\"");

    private static final List<String> CHECKOUT_FIELDS = List.of(
            "fullName", "email", "addressLine1", "addressLine2", "city",
            "postalCode", "country", "cardholderName", "expiryMonth", "expiryYear");

    @Test
    void checkoutFormFieldInputsShouldHaveLiteralIdsMatchingTheirLabels() throws IOException {
        String template = read("templates/checkout/form.html");

        SoftAssertions.assertSoftly(softly -> {
            for (String field : CHECKOUT_FIELDS) {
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
            String html = resource.getContentAsString(StandardCharsets.UTF_8);
            Matcher tags = INPUT_TAG.matcher(html);
            while (tags.find()) {
                String tag = tags.group();
                Matcher field = TH_FIELD.matcher(tag);
                if (field.find() && !tag.contains("type=\"hidden\"")
                        && !tag.contains(" id=\"" + field.group(1) + "\"")) {
                    offenders.add(resource.getFilename() + ":" + field.group(1));
                }
            }
        }

        assertThat(templates).as("scanned templates").isNotEmpty();
        assertThat(offenders).as("visible th:field inputs without a literal id").isEmpty();
    }

    private static void assertFieldHasLiteralIdAndLabel(SoftAssertions softly, String template, String field) {
        softly.assertThat(inputTagsWithThField(template, field))
                .as("input tag with th:field for %s", field)
                .singleElement(InstanceOfAssertFactories.STRING)
                .contains(" id=\"" + field + "\"");
        softly.assertThat(template)
                .as("label for %s", field)
                .contains("<label for=\"" + field + "\">");
    }

    private static List<String> inputTagsWithThField(String template, String field) {
        String thField = "th:field=\"*{" + field + "}\"";
        List<String> tags = new ArrayList<>();
        Matcher matcher = INPUT_TAG.matcher(template);
        while (matcher.find()) {
            if (matcher.group().contains(thField)) {
                tags.add(matcher.group());
            }
        }
        return tags;
    }

    private static String read(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }
}
