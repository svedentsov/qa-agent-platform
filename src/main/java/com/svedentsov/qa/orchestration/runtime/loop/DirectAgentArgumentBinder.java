package com.svedentsov.qa.orchestration.runtime.loop;

import java.util.*;
import java.util.regex.Matcher;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;
import static com.svedentsov.qa.orchestration.runtime.loop.JsonArgumentScanner.*;

/** Binds named and structured arguments for direct agent calls. */
final class DirectAgentArgumentBinder {

    static Map<String, Object> directAgentArguments(String remainder, String fullQuery) {
        // A named JSON envelope is authoritative. Parse it before the generic
        // scalar scanner: prose inside JSON string values may legitimately
        // contain fragments such as "incident: checkout", which otherwise
        // look like additional top-level named arguments and prevent payload
        // unwrapping.
        Map<String, Object> jsonEnvelope = unwrapSingleJsonPayload(
            parseNamedJsonObjectArguments(remainder)
        );
        if (!jsonEnvelope.isEmpty()) {
            return jsonEnvelope;
        }
        Map<String, Object> namedArguments = parseNamedArguments(remainder);
        Map<String, Object> unwrappedPayload = unwrapSingleJsonPayload(namedArguments);
        if (!unwrappedPayload.isEmpty()) {
            return unwrappedPayload;
        }
        if (!namedArguments.isEmpty()) {
            return namedArguments;
        }
        Map<String, Object> arguments = parseJsonArguments(remainder);
        if (!arguments.isEmpty()) {
            return arguments;
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        String task = hasText(remainder) ? remainder : fullQuery;
        if (hasText(task)) {
            fallback.put("query", task);
            fallback.put("task", task);
        }
        return fallback;
    }

    static Map<String, Object> unwrapSingleJsonPayload(Map<String, Object> arguments) {
        if (arguments == null || arguments.size() != 1) {
            return new LinkedHashMap<>();
        }
        Map.Entry<String, Object> entry = arguments.entrySet().iterator().next();
        String key = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase(Locale.ROOT);
        if (!List.of("json", "payload", "arguments", "args", "body").contains(key)
            || !(entry.getValue() instanceof Map<?, ?> nested)) {
            return new LinkedHashMap<>();
        }
        return stringKeyMap(nested);
    }

    static Map<String, Object> parseNamedArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.putAll(parseNamedJsonArrayArguments(value));
        result.putAll(parseNamedJsonObjectArguments(value));
        parseNamedScalarArguments(value).forEach(result::putIfAbsent);
        return result;
    }

    static Map<String, Object> parseNamedJsonArrayArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        int index = 0;
        while (index < value.length()) {
            int arrayStart = value.indexOf('[', index);
            if (arrayStart < 0) {
                break;
            }
            String key = argumentKeyBeforeArray(value, arrayStart);
            String array = firstJsonArrayAt(value, arrayStart);
            if (!hasText(key) || !hasText(array)) {
                index = arrayStart + 1;
                continue;
            }
            try {
                Object parsed = OBJECT_MAPPER.readValue(array, Object.class);
                if (parsed instanceof List<?> list) {
                    result.put(key, list);
                }
                index = arrayStart + array.length();
            } catch (Exception ignored) {
                index = arrayStart + 1;
            }
        }
        return result;
    }

    static Map<String, Object> parseNamedJsonObjectArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        int index = 0;
        while (index < value.length()) {
            int objectStart = value.indexOf('{', index);
            if (objectStart < 0) {
                break;
            }
            String key = argumentKeyBeforeJsonValue(value, objectStart);
            String object = firstJsonObjectAt(value, objectStart);
            if (!hasText(key) || !hasText(object)) {
                index = objectStart + 1;
                continue;
            }
            try {
                Object parsed = OBJECT_MAPPER.readValue(object, Object.class);
                if (parsed instanceof Map<?, ?> map) {
                    result.put(key, stringKeyMap(map));
                }
                index = objectStart + object.length();
            } catch (Exception ignored) {
                index = objectStart + 1;
            }
        }
        return result;
    }

    static Map<String, Object> parseNamedScalarArguments(String value) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (value == null || value.isBlank()) {
            return result;
        }
        Matcher matcher = NAMED_SCALAR_ARGUMENT.matcher(value);
        while (matcher.find()) {
            String key = matcher.group(1);
            String rawValue = matcher.group(2);
            if (hasText(key) && rawValue != null) {
                result.put(key, parseScalarValue(rawValue));
            }
        }
        return result;
    }

    static String argumentKeyBeforeArray(String value, int arrayStart) {
        return argumentKeyBeforeJsonValue(value, arrayStart);
    }

    static String argumentKeyBeforeJsonValue(String value, int valueStart) {
        int cursor = valueStart - 1;
        while (cursor >= 0 && Character.isWhitespace(value.charAt(cursor))) {
            cursor--;
        }
        if (cursor < 0 || (value.charAt(cursor) != ':' && value.charAt(cursor) != '=')) {
            return "";
        }
        cursor--;
        while (cursor >= 0 && Character.isWhitespace(value.charAt(cursor))) {
            cursor--;
        }
        int end = cursor + 1;
        while (cursor >= 0 && isArgumentKeyCharacter(value.charAt(cursor))) {
            cursor--;
        }
        String key = value.substring(cursor + 1, end).trim();
        return isCanonicalArgumentKey(key) ? key : "";
    }

    static boolean isArgumentKeyCharacter(char value) {
        return Character.isLetterOrDigit(value) || value == '_' || value == '-' || value == '.';
    }

    static boolean isCanonicalArgumentKey(String value) {
        return value != null && value.matches("[A-Za-z][A-Za-z0-9_.-]*");
    }
}
