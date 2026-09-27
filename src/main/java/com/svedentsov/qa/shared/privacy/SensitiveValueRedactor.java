package com.svedentsov.qa.shared.privacy;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Domain-neutral recursive secret redaction boundary for values that may be
 * persisted, logged or exposed to an operator UI.
 */
public final class SensitiveValueRedactor {

    public static final String VERSION = "sensitive-value-redactor-v1";

    public static final String REDACTED = "[скрыто]";

    private static final Set<String> SAFE_BOOLEAN_EVIDENCE_KEYS = Set.of(
            "authorizationCheckedBeforeApproval"
    );
    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(content|answer|prompt|rawContent|rawPrompt|secret|token|password|credential|authorization|apiKey|api_key|bearer)"
                    + "|.*(secret|token|password|credential|authorization|api[-_]?key).*"
    );
    private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
            "(?i)(password|passwd|token|secret|credential|api[-_]?key|authorization)\\s*[:=]\\s*[^\\s,;]+"
    );
    private static final Pattern ENV_EXPORT_SECRET_ASSIGNMENT = Pattern.compile(
            "(?im)\\b(export\\s+)?([A-Z_][A-Z0-9_]*(?:TOKEN|SECRET|PASSWORD|PASSWD|API_KEY|AUTHORIZATION|CREDENTIAL)[A-Z0-9_]*)\\s*=\\s*[^\\s,;]+"
    );
    private static final Pattern URL_USERINFO = Pattern.compile(
            "(?i)\\b([a-z][a-z0-9+.-]*://)([^@\\s/]+)@"
    );
    private static final Pattern QUERY_OR_BODY_SECRET = Pattern.compile(
            "(?i)([?&;](?:api[-_]?key|access[-_]?token|token|secret|password|authorization)=)[^&#;\\s]+"
    );
    private static final Pattern JSON_SECRET_PAIR = Pattern.compile(
            "(?i)(\"?(?:api[-_]?key|access[-_]?token|token|secret|password|authorization)\"?\\s*[:=]\\s*\"?)[^\"\\s,;}]+"
    );
    private static final Pattern AUTHORIZATION_VALUE = Pattern.compile(
            "(?i)\\b(authorization\\s*[:=]\\s*)(?:bearer\\s+|basic\\s+)?[^\\r\\n,;]+"
    );
    private static final Pattern SECRET_VALUE = Pattern.compile(
            "(SECRET[_-][A-Za-z0-9._:-]+|TOKEN[_-][A-Za-z0-9._:-]+|PASSWORD[_-][A-Za-z0-9._:-]+|(?i:Bearer\\s+[A-Za-z0-9._~+/=-]+|sk-[A-Za-z0-9]{8,}))"
    );

    private SensitiveValueRedactor() {
    }

    public static String redactText(String value) {
        if (value == null || value.isBlank()) {
            return value == null ? "" : value.trim();
        }
        String redacted = URL_USERINFO.matcher(value).replaceAll("$1" + REDACTED + "@");
        redacted = QUERY_OR_BODY_SECRET.matcher(redacted).replaceAll("$1" + REDACTED);
        redacted = JSON_SECRET_PAIR.matcher(redacted).replaceAll("$1" + REDACTED);
        redacted = AUTHORIZATION_VALUE.matcher(redacted).replaceAll("$1" + REDACTED);
        redacted = ENV_EXPORT_SECRET_ASSIGNMENT.matcher(redacted).replaceAll(match -> {
            String prefix = match.group(1) == null ? "" : match.group(1);
            return prefix + match.group(2) + "=" + REDACTED;
        });
        redacted = SECRET_ASSIGNMENT.matcher(redacted).replaceAll(match -> {
            String text = match.group();
            int separator = Math.max(text.indexOf(':'), text.indexOf('='));
            return separator < 0 ? REDACTED : text.substring(0, separator + 1) + REDACTED;
        });
        redacted = SECRET_VALUE.matcher(redacted).replaceAll(REDACTED);
        return redacted.trim();
    }

    public static Map<String, Object> redactMap(Map<String, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> redacted = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && value != null) {
                redacted.put(key, redactValue(key, value));
            }
        });
        return Collections.unmodifiableMap(redacted);
    }

    public static Map<String, Object> redactNullableMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> redacted = new LinkedHashMap<>();
        source.forEach((key, value) -> redacted.put(key, value == null ? null : redactValue(key, value)));
        return Collections.unmodifiableMap(redacted);
    }

    public static Object redactValue(Object value) {
        return redactValue(null, value);
    }

    public static Object redactValue(String key, Object value) {
        if (value == null) {
            return null;
        }
        String safeKey = key == null ? "" : key.trim();
        if (isSafeTelemetryMetric(safeKey, value)) {
            return value;
        }
        if (!safeKey.isBlank() && SENSITIVE_KEY.matcher(safeKey).matches()) {
            return REDACTED;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((nestedKey, nestedValue) -> {
                if (nestedKey != null) {
                    String safeNestedKey = String.valueOf(nestedKey);
                    nested.put(safeNestedKey, nestedValue == null ? null : redactValue(safeNestedKey, nestedValue));
                }
            });
            return Collections.unmodifiableMap(nested);
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .map(item -> redactValue(null, item))
                    .toList();
        }
        if (value instanceof String text) {
            return redactText(text);
        }
        return value;
    }

    private static boolean isSafeTelemetryMetric(String key, Object value) {
        if (key == null || key.isBlank() || !(value instanceof Number || value instanceof Boolean)) {
            return false;
        }
        if (value instanceof Boolean && SAFE_BOOLEAN_EVIDENCE_KEYS.contains(key)) {
            return true;
        }
        String normalized = key.replace("_", "").replace("-", "").toLowerCase();
        return normalized.endsWith("tokens")
                || normalized.endsWith("tokencount")
                || normalized.endsWith("cost")
                || normalized.endsWith("count")
                || normalized.endsWith("exceeded")
                || normalized.endsWith("known");
    }
}
