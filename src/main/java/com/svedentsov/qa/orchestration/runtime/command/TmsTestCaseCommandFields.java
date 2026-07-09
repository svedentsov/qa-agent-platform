package com.svedentsov.qa.orchestration.runtime.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Описывает вложенный компонент TMS Test Case Command Fields, используемый в контуре детерминированных команд agent runtime.
 */
final class TmsTestCaseCommandFields {

    static final String TITLE = "title";
    static final String DESCRIPTION = "description";
    static final String PRECONDITIONS = "preconditions";
    static final String EXPECTED_RESULT = "expectedresult";
    static final String PRIORITY = "priority";
    static final String STATUS = "status";
    static final String TYPE = "type";
    static final String STEP_ACTION = "stepaction";
    static final String STEP_EXPECTED_RESULT = "stepexpectedresult";

    private static final Map<String, String> ALIASES = aliases();

    private TmsTestCaseCommandFields() {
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
        alias(aliases, TITLE, "title", "name", "test title", "test name", "case title",
                "название",
                "имя",
                "заголовок",
                "название теста",
                "заголовок теста");
        alias(aliases, DESCRIPTION, "description", "desc", "details",
                "описание",
                "детали");
        alias(aliases, PRECONDITIONS, "preconditions", "precondition", "pre conditions", "prerequisites", "setup",
                "предусловия",
                "предусловие",
                "условия");
        alias(aliases, EXPECTED_RESULT, "expected result", "expectedresult", "expected_result", "expected-result", "expected", "result",
                "ожидаемый результат",
                "ожидаемый итог",
                "результат");
        alias(aliases, PRIORITY, "priority",
                "приоритет");
        alias(aliases, STATUS, "status", "state",
                "статус",
                "состояние");
        alias(aliases, TYPE, "type", "test type", "case type",
                "тип",
                "тип теста");
        alias(aliases, STEP_ACTION, "step action", "test step action",
                "действие шага",
                "текст шага");
        alias(aliases, STEP_EXPECTED_RESULT, "step expected result", "expected result step", "expected result of step",
                "ожидаемый результат шага",
                "результат шага");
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
