package com.svedentsov.qa.orchestration.runtime.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Описывает вложенный компонент Integration Command Fields, используемый в контуре детерминированных команд agent runtime.
 */
final class IntegrationCommandFields {

    static final String NAME = "name";
    static final String TYPE = "type";
    static final String BASE_URL = "baseUrl";
    static final String DESCRIPTION = "description";
    static final String AUTH_METHOD = "authMethod";
    static final String USERNAME = "username";
    static final String TOKEN = "token";
    static final String SYNC_FREQUENCY = "syncFrequency";
    static final String MAX_ARTIFACTS = "maxArtifacts";
    static final String SYNC_START_DATE = "syncStartDate";
    static final String CUSTOM_PARAMS = "customParams";
    static final String ACCESS_ROLES = "accessRoles";

    private static final Map<String, String> ALIASES = aliases();

    private IntegrationCommandFields() {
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
        alias(aliases, NAME, "name", "title",
                "название",
                "имя");
        alias(aliases, TYPE, "type", "integration type",
                "тип",
                "тип интеграции");
        alias(aliases, BASE_URL, "url", "base url", "baseUrl", "endpoint",
                "адрес",
                "базовый url");
        alias(aliases, DESCRIPTION, "description", "desc",
                "описание");
        alias(aliases, AUTH_METHOD, "auth", "auth method", "authMethod", "authentication",
                "аутентификация",
                "метод аутентификации");
        alias(aliases, USERNAME, "username", "user", "login",
                "логин",
                "пользователь");
        alias(aliases, TOKEN, "token", "secret", "api key", "apikey",
                "токен",
                "секрет",
                "ключ");
        alias(aliases, SYNC_FREQUENCY, "sync frequency", "syncFrequency", "frequency", "cron",
                "частота",
                "частота синхронизации");
        alias(aliases, MAX_ARTIFACTS, "max artifacts", "maxArtifacts", "limit",
                "лимит",
                "макс артефактов");
        alias(aliases, SYNC_START_DATE, "sync start date", "syncStartDate", "start date",
                "дата старта");
        alias(aliases, CUSTOM_PARAMS, "custom params", "customParams", "params", "parameters",
                "параметры");
        alias(aliases, ACCESS_ROLES, "access roles", "accessRoles", "roles",
                "роли",
                "роли доступа");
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
