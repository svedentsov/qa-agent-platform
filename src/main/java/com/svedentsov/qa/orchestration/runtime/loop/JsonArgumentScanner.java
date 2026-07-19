package com.svedentsov.qa.orchestration.runtime.loop;

import com.fasterxml.jackson.core.type.TypeReference;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Scans and converts JSON/scalar argument fragments. */
final class JsonArgumentScanner {

    static Map<String, Object> parseJsonArguments(String value) {
        if (value == null) {
            return new LinkedHashMap<>();
        }
        String extracted = firstJsonObject(value);
        String trimmed = hasText(extracted) ? extracted : value.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = OBJECT_MAPPER.readValue(trimmed, new TypeReference<>() {
            });
            Object arguments = parsed.get("arguments");
            if (arguments instanceof Map<?, ?> nested) {
                return stringKeyMap(nested);
            }
            return stringKeyMap(parsed);
        } catch (Exception ignored) {
            return new LinkedHashMap<>();
        }
    }

    static String firstJsonArrayAt(String value, int start) {
        if (value == null || start < 0 || start >= value.length() || value.charAt(start) != '[') {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < value.length(); index++) {
            char current = value.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '[') {
                depth++;
            } else if (current == ']') {
                depth--;
                if (depth == 0) {
                    return value.substring(start, index + 1).trim();
                }
            }
        }
        return "";
    }

    static String firstJsonObject(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        int start = value.indexOf('{');
        if (start < 0) {
            return "";
        }
        return firstJsonObjectAt(value, start);
    }

    static String firstJsonObjectAt(String value, int start) {
        if (value == null || start < 0 || start >= value.length() || value.charAt(start) != '{') {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < value.length(); index++) {
            char current = value.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0) {
                    return value.substring(start, index + 1).trim();
                }
            }
        }
        return "";
    }

    static Object parseScalarValue(String rawValue) {
        String value = rawValue == null ? "" : rawValue.trim();
        if (value.startsWith("\"") && value.endsWith("\"")) {
            try {
                return OBJECT_MAPPER.readValue(value, String.class);
            } catch (Exception ignored) {
                return value.substring(1, value.length() - 1);
            }
        }
        if (value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length() - 1).replace("\\'", "'");
        }
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        if ("null".equalsIgnoreCase(value)) {
            return null;
        }
        try {
            if (value.contains(".")) {
                return Double.parseDouble(value);
            }
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return value;
        }
    }

    static Map<String, Object> stringKeyMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source == null) {
            return result;
        }
        source.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), value);
            }
        });
        return result;
    }
}
