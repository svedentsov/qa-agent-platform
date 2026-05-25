package com.svedentsov.qa.agentops.application.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class RuntimeDiagnosticsPayloadSanitizer {

    private static final String MASK = "***";

    public SanitizedPayload sanitize(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return new SanitizedPayload(Map.of(), List.of());
        }
        List<String> redactedFields = new ArrayList<>();
        Map<String, Object> sanitized = sanitizeMap(payload, "", redactedFields);
        return new SanitizedPayload(sanitized, redactedFields.stream().distinct().toList());
    }

    @SuppressWarnings("unchecked")
    private Object sanitizeValue(String key, Object value, String path, List<String> redactedFields) {
        String currentPath = path.isBlank() ? key : path + "." + key;
        if (isSensitiveKey(key)) {
            redactedFields.add(currentPath);
            return MASK;
        }
        if (value instanceof Map<?, ?> rawMap) {
            Map<String, Object> nested = new LinkedHashMap<>();
            rawMap.forEach((nestedKey, nestedValue) -> {
                if (nestedKey != null) {
                    nested.put(String.valueOf(nestedKey), nestedValue);
                }
            });
            return sanitizeMap(nested, currentPath, redactedFields);
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(item -> item instanceof Map<?, ?> map
                            ? sanitizeValue(key, map, currentPath, redactedFields)
                            : item)
                    .toList();
        }
        if (value instanceof CharSequence text && looksLikeSecret(text.toString())) {
            redactedFields.add(currentPath);
            return MASK;
        }
        return value;
    }

    private Map<String, Object> sanitizeMap(Map<String, Object> payload, String path, List<String> redactedFields) {
        Map<String, Object> result = new LinkedHashMap<>();
        payload.forEach((key, value) -> {
            if (key != null) {
                result.put(key, sanitizeValue(key, value, path, redactedFields));
            }
        });
        return result;
    }

    private boolean isSensitiveKey(String key) {
        String normalized = key == null ? "" : key.toLowerCase(Locale.ROOT);
        return normalized.contains("password")
                || normalized.contains("passwd")
                || normalized.contains("secret")
                || normalized.contains("token")
                || normalized.contains("authorization")
                || normalized.contains("auth")
                || normalized.contains("apikey")
                || normalized.contains("api_key")
                || normalized.contains("email")
                || normalized.contains("phone")
                || normalized.contains("passport")
                || normalized.contains("ssn");
    }

    private boolean looksLikeSecret(String value) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.matches("(?i)^bearer\\s+.+")
                || trimmed.matches("(?i)^basic\\s+.+")
                || trimmed.matches("(?i).*(api[_-]?key|secret|token)=.+");
    }

    public record SanitizedPayload(Map<String, Object> payload, List<String> redactedFields) {
    }
}
