package com.example.ecommerce;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Static guard for the Sonar exclusion e1 in {@code pom.xml}: Web:PageWithoutTitleCheck is disabled for every
 * template, so every page template (anything outside {@code fragments/}) must take its {@code <title>} from the
 * layout head fragment. Covers templates that {@link RenderedPageGuardsTest} does not render, such as
 * {@code error/error.html}, and any template added later.
 */
class TemplateHeadFragmentTest {

    private static final String HEAD_FRAGMENT = "th:replace=\"~{fragments/layout :: head(";

    @Test
    void everyPageTemplateShouldUseTheLayoutHeadFragment() throws IOException {
        Resource[] templates = new PathMatchingResourcePatternResolver()
                .getResources("classpath:templates/**/*.html");
        List<String> scanned = new ArrayList<>();
        List<String> offenders = new ArrayList<>();

        for (Resource resource : templates) {
            String path = templatePath(resource);
            if (path.startsWith("fragments/")) {
                continue;
            }
            scanned.add(path);
            if (!resource.getContentAsString(StandardCharsets.UTF_8).contains(HEAD_FRAGMENT)) {
                offenders.add(path);
            }
        }

        assertThat(scanned).as("scanned page templates").isNotEmpty().contains("error/error.html");
        assertThat(offenders).as("page templates not using %s...)}", HEAD_FRAGMENT).isEmpty();
    }

    /** Path relative to the {@code templates/} classpath root, e.g. {@code error/error.html}. */
    private static String templatePath(Resource resource) throws IOException {
        String uri = resource.getURI().toString();
        return uri.substring(uri.lastIndexOf("/templates/") + "/templates/".length());
    }
}
