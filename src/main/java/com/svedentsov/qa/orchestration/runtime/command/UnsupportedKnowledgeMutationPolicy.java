package com.svedentsov.qa.orchestration.runtime.command;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Detects Knowledge mutations that must reach the native runtime so it can return an explicit
 * no-side-effect decision instead of being mistaken for a quoted RAG source lookup.
 */
public final class UnsupportedKnowledgeMutationPolicy {

    private static final Pattern KNOWLEDGE_PAGE_ID = Pattern.compile(
            "(?iu)(?:/knowledge(?:/pages?)?/|страниц\\S*[\\s\u00A0]+(?:id[\\s\u00A0]*)?)"
                    + "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"
    );

    private UnsupportedKnowledgeMutationPolicy() {
    }

    public static boolean requiresRuntimeDecision(String query) {
        return isUnsupportedCreate(query) || isUnsupportedAnaphoricMove(query);
    }

    public static boolean isUnsupportedCreate(String query) {
        String normalized = normalizedKnowledgePageQuery(query);
        return normalized != null
                && containsAny(normalized, "создай", "создать", "create");
    }

    public static boolean isUnsupportedAnaphoricMove(String query) {
        String normalized = normalizedKnowledgePageQuery(query);
        return normalized != null
                && containsAny(normalized, "перемести", "переместить", "move")
                && !KNOWLEDGE_PAGE_ID.matcher(query).find();
    }

    private static String normalizedKnowledgePageQuery(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(normalized, "страниц", "knowledge page", "knowledge-page")
                ? normalized
                : null;
    }

    private static boolean containsAny(String value, String... needles) {
        if (value == null || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle != null && !needle.isBlank() && value.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
