package com.svedentsov.qa.orchestration.runtime.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Описывает вложенный компонент Scheduled Job Command Fields, используемый в контуре детерминированных команд agent runtime.
 */
final class ScheduledJobCommandFields {

    static final String NAME = "name";
    static final String DESCRIPTION = "description";
    static final String TRIGGER_TYPE = "triggerType";
    static final String CRON_EXPRESSION = "cronExpression";
    static final String INTERVAL_MS = "intervalMs";
    static final String EXECUTE_AT = "executeAt";
    static final String TIME_ZONE = "timeZone";
    static final String HANDLER_CLASS = "handlerClass";
    static final String PARAMETERS = "parameters";
    static final String EXECUTION_MODE = "executionMode";
    static final String DETERMINISTIC_HANDLER_CLASS = "deterministicHandlerClass";
    static final String DETERMINISTIC_PARAMETERS = "deterministicParameters";
    static final String GATE_HANDLER_CLASS = "gateHandlerClass";
    static final String GATE_PARAMETERS = "gateParameters";
    static final String MAX_RETRIES = "maxRetries";
    static final String TIMEOUT_MS = "timeoutMs";
    static final String ENABLED = "enabled";
    static final String PROJECT_ID = "projectId";
    static final String PIPELINE_NAME = "pipelineName";
    static final String TARGET_TYPE = "targetType";
    static final String TARGET_NAME = "targetName";
    static final String MAPPING_LEVEL = "mappingLevel";
    static final String OWNER = "owner";
    static final String PARAMETER_SCHEMA_ID = "parameterSchemaId";
    static final String RETRY_STRATEGY = "retryStrategy";
    static final String RETRY_INITIAL_DELAY_MS = "retryInitialDelayMs";
    static final String RETRY_MULTIPLIER = "retryMultiplier";
    static final String RETRY_MAX_DELAY_MS = "retryMaxDelayMs";
    static final String RETRY_DELAY_SEQUENCE = "retryDelaySequence";

    private static final Map<String, String> ALIASES = aliases();

    private ScheduledJobCommandFields() {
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

    static boolean supported(String field) {
        return canonical(field).isPresent();
    }

    private static Map<String, String> aliases() {
        Map<String, String> aliases = new LinkedHashMap<>();
        alias(aliases, NAME, "name", "title", "rename", "caption",
                "название",
                "имя",
                "заголовок");
        alias(aliases, DESCRIPTION, "description", "desc",
                "описание");
        alias(aliases, TRIGGER_TYPE, "trigger", "trigger type", "triggerType",
                "триггер",
                "тип запуска",
                "тип триггера");
        alias(aliases, CRON_EXPRESSION, "cron", "cron expression", "cronExpression",
                "крон",
                "крон выражение");
        alias(aliases, INTERVAL_MS, "interval", "interval ms", "intervalMs",
                "интервал",
                "интервал мс");
        alias(aliases, EXECUTE_AT, "execute at", "executeAt", "run at", "start at",
                "время запуска",
                "дата запуска");
        alias(aliases, TIME_ZONE, "timezone", "time zone", "timeZone",
                "часовой пояс");
        alias(aliases, HANDLER_CLASS, "handler", "handler class", "handlerClass",
                "обработчик",
                "класс обработчика");
        alias(aliases, PARAMETERS, "parameters", "params", "payload",
                "параметры");
        alias(aliases, EXECUTION_MODE, "execution mode", "executionMode", "mode",
                "режим",
                "режим выполнения");
        alias(aliases, DETERMINISTIC_HANDLER_CLASS, "deterministic handler", "deterministicHandlerClass");
        alias(aliases, DETERMINISTIC_PARAMETERS, "deterministic parameters", "deterministicParameters");
        alias(aliases, GATE_HANDLER_CLASS, "gate handler", "gateHandlerClass");
        alias(aliases, GATE_PARAMETERS, "gate parameters", "gateParameters");
        alias(aliases, MAX_RETRIES, "max retries", "maxRetries", "retries",
                "попытки",
                "макс попыток");
        alias(aliases, TIMEOUT_MS, "timeout", "timeout ms", "timeoutMs",
                "таймаут");
        alias(aliases, ENABLED, "enabled", "active", "status",
                "включена",
                "активна",
                "статус");
        alias(aliases, PROJECT_ID, "project", "project id", "projectId",
                "проект");
        alias(aliases, PIPELINE_NAME, "pipeline", "pipeline name", "pipelineName",
                "пайплайн");
        alias(aliases, TARGET_TYPE, "target type", "targetType",
                "тип цели");
        alias(aliases, TARGET_NAME, "target name", "targetName",
                "цель",
                "имя цели");
        alias(aliases, MAPPING_LEVEL, "mapping level", "mappingLevel",
                "уровень маппинга");
        alias(aliases, OWNER, "owner",
                "владелец");
        alias(aliases, PARAMETER_SCHEMA_ID, "parameter schema", "parameterSchemaId", "schema",
                "схема");
        alias(aliases, RETRY_STRATEGY, "retry strategy", "retryStrategy",
                "стратегия повторов");
        alias(aliases, RETRY_INITIAL_DELAY_MS, "retry initial delay", "retryInitialDelayMs",
                "задержка повтора");
        alias(aliases, RETRY_MULTIPLIER, "retry multiplier", "retryMultiplier",
                "множитель повторов");
        alias(aliases, RETRY_MAX_DELAY_MS, "retry max delay", "retryMaxDelayMs",
                "макс задержка");
        alias(aliases, RETRY_DELAY_SEQUENCE, "retry delay sequence", "retryDelaySequence",
                "последовательность задержек");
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

    private static Iterable<Map.Entry<String, String>> aliasesBySpecificity() {
        return ALIASES.entrySet().stream()
                .sorted((left, right) -> Integer.compare(right.getKey().length(), left.getKey().length()))
                .toList();
    }
}
