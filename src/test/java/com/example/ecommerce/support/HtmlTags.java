package com.example.ecommerce.support;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Linear (possessive, java:S8786 / S5852) regex helpers for asserting on rendered or template HTML.
 */
public final class HtmlTags {

    /** An {@code <input>} tag whose attribute values contain no {@code >} (rendered HTML). */
    public static final Pattern INPUT_TAG = Pattern.compile("<input\\b[^>]*+>");

    /**
     * An {@code <input>}, {@code <select>} or {@code <textarea>} start tag; quoted attribute values may contain
     * {@code >} (e.g. {@code th:if="${x > 0}"}). The alternatives start with disjoint characters and every
     * quantifier is possessive, so matching is linear.
     */
    public static final Pattern FORM_CONTROL_TAG = Pattern.compile(
            "<(?:input|select|textarea)\\b(?:[^>\"']++|\"[^\"]*+\"|'[^']*+')*+>");

    private HtmlTags() {
    }

    /** First rendered input with the given name. */
    public static String inputTag(String html, String name) {
        Matcher input = INPUT_TAG.matcher(html);
        while (input.find()) {
            if (input.group().contains("name=\"" + name + "\"")) {
                return input.group();
            }
        }
        throw new AssertionError("input " + name + " not rendered");
    }

    /** All input, select and textarea start tags, in document order. */
    public static List<String> formControlTags(String html) {
        List<String> tags = new ArrayList<>();
        Matcher matcher = FORM_CONTROL_TAG.matcher(html);
        while (matcher.find()) {
            tags.add(matcher.group());
        }
        return tags;
    }

    /** Value of a double-quoted attribute, or {@code null} when absent (the pattern depends on the name). */
    public static String attribute(String tag, String name) {
        Matcher matcher = Pattern.compile("\\s" + Pattern.quote(name) + "=\"([^\"]*+)\"").matcher(tag);
        return matcher.find() ? matcher.group(1) : null;
    }
}
