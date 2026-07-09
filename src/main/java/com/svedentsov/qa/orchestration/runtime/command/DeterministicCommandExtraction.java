package com.svedentsov.qa.orchestration.runtime.command;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Хранит компактный набор данных Deterministic Command Extraction, передаваемый внутри контура детерминированных команд agent runtime.
 */
public record DeterministicCommandExtraction(
        DeterministicCommandDomain domain,
        DeterministicCommandIntent intent,
        String targetType,
        String targetId,
        String field,
        String value,
        DeterministicCommandRisk risk,
        boolean requiresConfirmation,
        double confidence,
        String parserId,
        String rawText,
        Map<String, Object> metadata
) {
    public DeterministicCommandExtraction {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(intent, "intent");
        targetType = MultilingualCommandText.clean(targetType);
        targetId = MultilingualCommandText.clean(targetId);
        field = MultilingualCommandText.clean(field);
        value = value == null ? "" : value.trim();
        risk = risk == null ? DeterministicCommandRisk.MEDIUM : risk;
        requiresConfirmation = requiresConfirmation || risk.confirmationRequired();
        confidence = Math.max(0.0d, Math.min(1.0d, confidence));
        parserId = MultilingualCommandText.clean(parserId);
        rawText = rawText == null ? "" : rawText;
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        if (!MultilingualCommandText.hasText(targetType)) {
            throw new IllegalArgumentException("targetType is required");
        }
    }

    public static DeterministicCommandExtraction updateField(
            DeterministicCommandDomain domain,
            String targetType,
            String targetId,
            String field,
            String value,
            String rawText,
            String parserId
    ) {
        return new DeterministicCommandExtraction(
                domain,
                DeterministicCommandIntent.UPDATE_FIELD,
                targetType,
                targetId,
                field,
                value,
                DeterministicCommandRisk.LOW,
                false,
                0.95d,
                parserId,
                rawText,
                Map.of()
        );
    }

    public static DeterministicCommandExtraction fromMap(Map<String, Object> values) {
        Map<String, Object> source = commandMap(values);
        return new DeterministicCommandExtraction(
                enumValue(DeterministicCommandDomain.class, text(source, "domain", "commandDomain"), "domain"),
                enumValue(DeterministicCommandIntent.class, text(source, "intent", "commandIntent"), "intent"),
                text(source, "targetType"),
                text(source, "targetId"),
                text(source, "field"),
                text(source, "value"),
                enumValueOrDefault(
                        DeterministicCommandRisk.class,
                        text(source, "risk", "commandRisk"),
                        DeterministicCommandRisk.MEDIUM
                ),
                booleanValue(source.get("requiresConfirmation")),
                doubleValue(source.get("confidence"), 0.9d),
                text(source, "parserId"),
                text(source, "rawText"),
                mapValue(source.get("metadata"))
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("domain", domain.name());
        values.put("intent", intent.name());
        values.put("targetType", targetType);
        values.put("targetId", targetId);
        values.put("field", field);
        values.put("value", value);
        values.put("risk", risk.name());
        values.put("requiresConfirmation", requiresConfirmation);
        values.put("confidence", confidence);
        values.put("parserId", parserId);
        values.put("rawText", rawText);
        values.put("metadata", metadata);
        return Map.copyOf(values);
    }

    public boolean hasFieldValue() {
        return MultilingualCommandText.hasText(field) && MultilingualCommandText.hasText(value);
    }

    public DeterministicCommandExtraction withTargetId(String targetId) {
        return new DeterministicCommandExtraction(
                domain,
                intent,
                targetType,
                targetId,
                field,
                value,
                risk,
                requiresConfirmation,
                confidence,
                parserId,
                rawText,
                metadata
        );
    }

    public DeterministicCommandExtraction withValue(String value) {
        return new DeterministicCommandExtraction(
                domain,
                intent,
                targetType,
                targetId,
                field,
                value,
                risk,
                requiresConfirmation,
                confidence,
                parserId,
                rawText,
                metadata
        );
    }

    private static Map<String, Object> commandMap(Map<String, Object> values) {
        Map<String, Object> root = values == null ? Map.of() : values;
        Map<String, Object> nested = mapValue(root.get("command"));
        return nested.isEmpty() ? root : nested;
    }

    private static String text(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return "";
        }
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            Object value = values.get(key);
            if (value != null) {
                String text = MultilingualCommandText.clean(String.valueOf(value));
                if (MultilingualCommandText.hasText(text)) {
                    return text;
                }
            }
        }
        return "";
    }

    private static <T extends Enum<T>> T enumValue(Class<T> type, String value, String fieldName) {
        T result = enumValueOrDefault(type, value, null);
        if (result == null) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return result;
    }

    private static <T extends Enum<T>> T enumValueOrDefault(Class<T> type, String value, T defaultValue) {
        if (type == null || !MultilingualCommandText.hasText(value)) {
            return defaultValue;
        }
        String normalized = value.trim().replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(type, normalized);
        } catch (IllegalArgumentException ignored) {
            return defaultValue;
        }
    }

    private static boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String string && !string.isBlank()) {
            return Boolean.parseBoolean(string.trim());
        }
        return false;
    }

    private static double doubleValue(Object value, double defaultValue) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return Double.parseDouble(string.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }
}
