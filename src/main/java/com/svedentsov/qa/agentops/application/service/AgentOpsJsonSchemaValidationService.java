package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AgentOpsJsonSchemaValidationService {

    private static final TypeReference<Object> JSON_VALUE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public ValidationResult validate(AgentResult result, AgentOpsScenarioSchemaResolver.SchemaResolution resolution) {
        if (resolution == null || !resolution.enabled()) {
            return ValidationResult.skipped();
        }
        Object payload;
        try {
            payload = responsePayload(result);
        } catch (Exception error) {
            return ValidationResult.failed(
                    resolution.schemaName(),
                    resolution.schemaResolved(),
                    List.of(violation("$", "json_format", "Ответ агента не является валидным JSON: " + error.getMessage()))
            );
        }

        List<Violation> violations = new ArrayList<>();
        if (resolution.warning() != null) {
            violations.add(violation("$schema", "schema_unresolved", resolution.warning()));
        }
        if (resolution.schemaResolved()) {
            validateSchema(resolution.schema(), payload, "$", violations);
        }
        if (violations.isEmpty()) {
            return new ValidationResult("PASSED", resolution.schemaName(), resolution.schemaResolved(), true, true, List.of());
        }
        boolean hardFailure = violations.stream().anyMatch(item -> !"schema_unresolved".equals(item.code()));
        return new ValidationResult(
                hardFailure ? "FAILED" : "WARNING",
                resolution.schemaName(),
                resolution.schemaResolved(),
                true,
                !hardFailure,
                List.copyOf(violations)
        );
    }

    private Object responsePayload(AgentResult result) throws Exception {
        if (result == null || result.details() == null || result.details().isEmpty()) {
            throw new IllegalArgumentException("пустые детали ответа");
        }
        Object response = firstPresent(result.details(), "response", "output", "result", "answer", "content");
        if (response instanceof String text) {
            return objectMapper.readValue(extractJson(text), JSON_VALUE);
        }
        if (response instanceof Map<?, ?> || response instanceof List<?>) {
            return response;
        }
        Object details = result.details();
        if (details instanceof Map<?, ?> map && map.size() == 1) {
            Object onlyValue = map.values().stream().findFirst().orElse(null);
            if (onlyValue instanceof String text) {
                return objectMapper.readValue(extractJson(text), JSON_VALUE);
            }
        }
        return details;
    }

    private Object firstPresent(Map<String, Object> source, String... keys) {
        for (String key : keys) {
            if (source.containsKey(key) && source.get(key) != null) {
                return source.get(key);
            }
        }
        return null;
    }

    private String extractJson(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            throw new IllegalArgumentException("пустой JSON-текст");
        }
        String cleaned = rawText.replaceAll("(?s)```json\\s*|```", "").trim();
        int objectStart = cleaned.indexOf('{');
        int arrayStart = cleaned.indexOf('[');
        int start;
        int end;
        if (objectStart >= 0 && (arrayStart < 0 || objectStart < arrayStart)) {
            start = objectStart;
            end = cleaned.lastIndexOf('}');
        } else {
            start = arrayStart;
            end = cleaned.lastIndexOf(']');
        }
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("JSON-объект или массив не найден");
        }
        return cleaned.substring(start, end + 1);
    }

    @SuppressWarnings("unchecked")
    private void validateSchema(Map<String, Object> schema, Object value, String path, List<Violation> violations) {
        if (schema == null || schema.isEmpty()) {
            return;
        }
        Object type = schema.get("type");
        if (type != null && !matchesType(type, value)) {
            violations.add(violation(path, "type", "Ожидался тип " + displayType(type) + ", получен " + actualType(value) + "."));
            return;
        }
        Object enumValues = schema.get("enum");
        if (enumValues instanceof List<?> list && list.stream().noneMatch(item -> Objects.equals(item, value))) {
            violations.add(violation(path, "enum", "Значение не входит в допустимый enum."));
        }
        if (schema.containsKey("const") && !Objects.equals(schema.get("const"), value)) {
            violations.add(violation(path, "const", "Значение не соответствует const."));
        }
        if (value instanceof Map<?, ?> objectValue) {
            validateObject(schema, (Map<String, Object>) objectValue, path, violations);
        }
        if (value instanceof List<?> listValue) {
            validateArray(schema, listValue, path, violations);
        }
        if (value instanceof String text) {
            validateString(schema, text, path, violations);
        }
        if (value instanceof Number number) {
            validateNumber(schema, number, path, violations);
        }
    }

    @SuppressWarnings("unchecked")
    private void validateObject(Map<String, Object> schema, Map<String, Object> value, String path, List<Violation> violations) {
        Object required = schema.get("required");
        if (required instanceof List<?> list) {
            for (Object item : list) {
                String field = item == null ? null : item.toString();
                if (field != null && !value.containsKey(field)) {
                    violations.add(violation(path + "." + field, "required", "Обязательное поле отсутствует."));
                }
            }
        }
        Object properties = schema.get("properties");
        if (properties instanceof Map<?, ?> rawProperties) {
            Map<String, Object> propertyMap = (Map<String, Object>) rawProperties;
            propertyMap.forEach((field, rawSchema) -> {
                if (rawSchema instanceof Map<?, ?> fieldSchema && value.containsKey(field)) {
                    validateSchema((Map<String, Object>) fieldSchema, value.get(field), path + "." + field, violations);
                }
            });
            if (Boolean.FALSE.equals(schema.get("additionalProperties"))) {
                value.keySet().stream()
                        .filter(field -> !propertyMap.containsKey(field))
                        .forEach(field -> violations.add(violation(path + "." + field, "additionalProperties", "Поле не описано в схеме.")));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void validateArray(Map<String, Object> schema, List<?> value, String path, List<Violation> violations) {
        Integer minItems = integer(schema.get("minItems"));
        Integer maxItems = integer(schema.get("maxItems"));
        if (minItems != null && value.size() < minItems) {
            violations.add(violation(path, "minItems", "Количество элементов меньше minItems."));
        }
        if (maxItems != null && value.size() > maxItems) {
            violations.add(violation(path, "maxItems", "Количество элементов больше maxItems."));
        }
        Object items = schema.get("items");
        if (items instanceof Map<?, ?> itemSchema) {
            for (int index = 0; index < value.size(); index++) {
                validateSchema((Map<String, Object>) itemSchema, value.get(index), path + "[" + index + "]", violations);
            }
        }
    }

    private void validateString(Map<String, Object> schema, String value, String path, List<Violation> violations) {
        Integer minLength = integer(schema.get("minLength"));
        Integer maxLength = integer(schema.get("maxLength"));
        if (minLength != null && value.length() < minLength) {
            violations.add(violation(path, "minLength", "Строка короче minLength."));
        }
        if (maxLength != null && value.length() > maxLength) {
            violations.add(violation(path, "maxLength", "Строка длиннее maxLength."));
        }
        Object pattern = schema.get("pattern");
        if (pattern instanceof String regex && !Pattern.compile(regex).matcher(value).find()) {
            violations.add(violation(path, "pattern", "Строка не соответствует pattern."));
        }
    }

    private void validateNumber(Map<String, Object> schema, Number value, String path, List<Violation> violations) {
        BigDecimal number = BigDecimal.valueOf(value.doubleValue());
        BigDecimal minimum = decimal(schema.get("minimum"));
        BigDecimal maximum = decimal(schema.get("maximum"));
        if (minimum != null && number.compareTo(minimum) < 0) {
            violations.add(violation(path, "minimum", "Число меньше minimum."));
        }
        if (maximum != null && number.compareTo(maximum) > 0) {
            violations.add(violation(path, "maximum", "Число больше maximum."));
        }
    }

    private boolean matchesType(Object schemaType, Object value) {
        if (schemaType instanceof List<?> list) {
            return list.stream().anyMatch(type -> matchesType(type, value));
        }
        String type = schemaType.toString();
        return switch (type) {
            case "object" -> value instanceof Map<?, ?>;
            case "array" -> value instanceof List<?>;
            case "string" -> value instanceof String;
            case "number" -> value instanceof Number;
            case "integer" -> value instanceof Number number && BigDecimal.valueOf(number.doubleValue()).stripTrailingZeros().scale() <= 0;
            case "boolean" -> value instanceof Boolean;
            case "null" -> value == null;
            default -> true;
        };
    }

    private String actualType(Object value) {
        if (value == null) return "null";
        if (value instanceof Map<?, ?>) return "объект";
        if (value instanceof List<?>) return "массив";
        if (value instanceof String) return "строка";
        if (value instanceof Number) return "число";
        if (value instanceof Boolean) return "булево значение";
        return value.getClass().getSimpleName();
    }

    private String displayType(Object schemaType) {
        if (schemaType instanceof List<?> list) {
            return list.stream().map(this::displayType).collect(java.util.stream.Collectors.joining(" или "));
        }
        if (schemaType == null) {
            return "не указан";
        }
        return switch (schemaType.toString()) {
            case "object" -> "объект";
            case "array" -> "массив";
            case "string" -> "строка";
            case "number" -> "число";
            case "integer" -> "целое число";
            case "boolean" -> "булево значение";
            case "null" -> "null";
            default -> schemaType.toString();
        };
    }

    private Integer integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Violation violation(String path, String code, String message) {
        return new Violation(path, code, message);
    }

    public record ValidationResult(
            String status,
            String schemaName,
            boolean schemaResolved,
            boolean jsonValid,
            boolean schemaValid,
            List<Violation> violations
    ) {
        static ValidationResult skipped() {
            return new ValidationResult("SKIPPED", null, false, false, false, List.of());
        }

        static ValidationResult failed(String schemaName, boolean schemaResolved, List<Violation> violations) {
            return new ValidationResult("FAILED", schemaName, schemaResolved, false, false, violations);
        }

        BigDecimal schemaScore() {
            if ("SKIPPED".equalsIgnoreCase(status)) {
                return null;
            }
            if ("PASSED".equalsIgnoreCase(status)) {
                return BigDecimal.ONE;
            }
            return "WARNING".equalsIgnoreCase(status) ? new BigDecimal("0.5") : BigDecimal.ZERO;
        }
    }

    public record Violation(String path, String code, String message) {
    }
}
