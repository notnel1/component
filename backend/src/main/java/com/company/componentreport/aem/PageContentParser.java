package com.company.componentreport.aem;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Turns the JSON of a page's jcr:content tree into a {@link PageContent}.
 * Pure function, no network: easy to unit test.
 */
public final class PageContentParser {

    private static final Pattern LANGUAGE_SEGMENT = Pattern.compile("^[a-z]{2}([-_][a-zA-Z]{2})?$");
    private static final DateTimeFormatter AEM_DATE =
            DateTimeFormatter.ofPattern("EEE MMM dd yyyy HH:mm:ss 'GMT'Z", Locale.ENGLISH);

    private PageContentParser() {}

    /**
     * @param pagePath   path of the cq:Page, e.g. /content/site/en/home
     * @param jcrContent JSON of pagePath/jcr:content (infinity)
     * @param idProperty name of the property that holds the component id (componentId)
     */
    public static PageContent parse(String pagePath, JsonNode jcrContent, String idProperty) {
        List<ComponentInstance> instances = new ArrayList<>();
        collect(pagePath + "/jcr:content", jcrContent, idProperty, instances);
        return new PageContent(
                pagePath,
                kindOf(pagePath),
                text(jcrContent, "jcr:title"),
                languageOf(pagePath, text(jcrContent, "jcr:language")),
                statusOf(text(jcrContent, "cq:lastReplicationAction")),
                parseDate(text(jcrContent, "cq:lastModified")),
                instances);
    }

    /** Builds a PageContent from the node list a QueryBuilder search returned (used for very large pages). */
    public static PageContent fromQueryHits(String pagePath, JsonNode jcrContent, List<ComponentInstance> instances) {
        return new PageContent(
                pagePath,
                kindOf(pagePath),
                text(jcrContent, "jcr:title"),
                languageOf(pagePath, text(jcrContent, "jcr:language")),
                statusOf(text(jcrContent, "cq:lastReplicationAction")),
                parseDate(text(jcrContent, "cq:lastModified")),
                instances);
    }

    private static void collect(String path, JsonNode node, String idProperty, List<ComponentInstance> out) {
        if (node == null || !node.isObject()) {
            return;
        }
        JsonNode id = node.get(idProperty);
        if (id != null && id.isString() && !id.stringValue().isBlank()) {
            out.add(new ComponentInstance(path, id.stringValue().trim()));
        }
        for (Map.Entry<String, JsonNode> child : node.properties()) {
            if (child.getValue().isObject()) {
                collect(path + "/" + child.getKey(), child.getValue(), idProperty, out);
            }
        }
    }

    static String kindOf(String path) {
        if (path.startsWith("/content/experience-fragments/")) {
            return "experience-fragment";
        }
        if (path.startsWith("/conf/")) {
            return "template";
        }
        return "page";
    }

    static String languageOf(String path, String jcrLanguage) {
        if (jcrLanguage != null && !jcrLanguage.isBlank()) {
            return jcrLanguage.replace('_', '-');
        }
        for (String segment : path.split("/")) {
            if (LANGUAGE_SEGMENT.matcher(segment).matches() && !segment.equals("jcr")) {
                return segment.replace('_', '-');
            }
        }
        return null;
    }

    static String statusOf(String replicationAction) {
        if (replicationAction == null) {
            return "draft";
        }
        return switch (replicationAction) {
            case "Activate" -> "published";
            case "Deactivate", "Delete" -> "unpublished";
            default -> "draft";
        };
    }

    static OffsetDateTime parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value); // ISO 8601, e.g. 2026-11-10T10:22:33.000Z
        } catch (DateTimeParseException ignored) {
            // fall through to AEM's JavaScript-style format
        }
        try {
            String trimmed = value.replaceAll("\\s*\\(.*\\)$", "");
            return OffsetDateTime.parse(trimmed, AEM_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value != null && value.isValueNode() ? value.asString() : null;
    }
}
