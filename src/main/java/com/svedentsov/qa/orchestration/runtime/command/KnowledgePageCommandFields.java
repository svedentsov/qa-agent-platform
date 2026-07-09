package com.svedentsov.qa.orchestration.runtime.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Описывает вложенный компонент Knowledge Page Command Fields, используемый в контуре детерминированных команд agent runtime.
 */
final class KnowledgePageCommandFields {

    static final String TITLE = "title";
    static final String CONTENT = "content";
    static final String CHANGE_DESCRIPTION = "changeDescription";
    static final String SPACE_ID = "spaceId";

    private static final Map<String, String> ALIASES = aliases();

    private KnowledgePageCommandFields() {
    }

    static Optional<String> canonical(String field) {
        String key = lookupKey(field);
        if (!MultilingualCommandText.hasText(key)) {
            return Optional.empty();
        }
        return Optional.ofNullable(ALIASES.get(key));
    }

    static Optional<String> mentionedIn(String text) {
        String normalized = " " + normalizedWords(text) + " ";
        for (Map.Entry<String, String> entry : aliasesBySpecificity()) {
            if (normalized.contains(" " + entry.getKey() + " ")) {
                return Optional.of(entry.getValue());
            }
        }
        String compact = lookupKey(text);
        for (Map.Entry<String, String> entry : aliasesBySpecificity()) {
            if (compact.contains(entry.getKey())) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }

    private static Map<String, String> aliases() {
        Map<String, String> aliases = new LinkedHashMap<>();
        alias(aliases, TITLE, "title", "name",
                "заголовок",
                "название");
        alias(aliases, CONTENT, "content", "body", "text",
                "контент",
                "содержание",
                "текст");
        alias(aliases, CHANGE_DESCRIPTION, "change description", "changeDescription", "changelog",
                "описание изменений",
                "комментарий");
        alias(aliases, SPACE_ID, "space", "space id", "spaceId",
                "пространство");
        return Map.copyOf(aliases);
    }

    private static void alias(Map<String, String> aliases, String canonical, String... values) {
        aliases.put(lookupKey(canonical), canonical);
        if (values == null) {
            return;
        }
        for (String value : values) {
            aliases.put(lookupKey(value), canonical);
        }
    }

    private static Iterable<Map.Entry<String, String>> aliasesBySpecificity() {
        return ALIASES.entrySet().stream()
                .sorted((left, right) -> Integer.compare(right.getKey().length(), left.getKey().length()))
                .toList();
    }

    private static String lookupKey(String value) {
        return MultilingualCommandText.foldForLookup(value)
                .replaceAll("[^\\p{L}\\p{N}]+", "")
                .trim();
    }

    private static String normalizedWords(String value) {
        return MultilingualCommandText.foldForLookup(value)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }
}
