package com.svedentsov.qa.orchestration.improvement.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Small neutral value helper shared by improvement ports and their callers. */
public final class ImprovementContractValues {

    private static final Pattern SECRET = Pattern.compile(
            "(?i)(token|secret|password|api[-_ ]?key|authorization)\\s*[:=]\\s*[^\\s,;]+"
    );

    private ImprovementContractValues() {
    }

    public static Map<String, Object> immutableMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, immutable(value)));
        return Collections.unmodifiableMap(result);
    }

    public static String safeErrorSummary(Throwable error) {
        Throwable cause = rootCause(error);
        if (cause == null) {
            return "UNKNOWN_FAILURE";
        }
        if (cause instanceof java.util.concurrent.TimeoutException) {
            return "DEPENDENCY_TIMEOUT";
        }
        if (cause instanceof SecurityException) {
            return "SECURITY_POLICY_FAILURE";
        }
        if (cause instanceof IllegalArgumentException) {
            return "INVALID_RESULT";
        }
        if (cause instanceof java.io.IOException) {
            return "DEPENDENCY_IO_FAILURE";
        }
        return "INTERNAL_FAILURE";
    }

    public static String safeText(String value) {
        return value == null ? "" : SECRET.matcher(value).replaceAll("$1=[скрыто]");
    }

    public static Map<String, Object> redactedMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, redacted(value)));
        return Collections.unmodifiableMap(result);
    }

    private static Object immutable(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((key, item) -> nested.put(String.valueOf(key), immutable(item)));
            return Collections.unmodifiableMap(nested);
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> nested = new ArrayList<>();
            iterable.forEach(item -> nested.add(immutable(item)));
            return Collections.unmodifiableList(nested);
        }
        return value;
    }

    private static Throwable rootCause(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && current.getCause() != null && depth < 16; depth++) {
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return current;
    }

    private static Object redacted(Object value) {
        if (value instanceof String text) {
            return safeText(text);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((key, item) -> nested.put(String.valueOf(key), redacted(item)));
            return Collections.unmodifiableMap(nested);
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> nested = new ArrayList<>();
            iterable.forEach(item -> nested.add(redacted(item)));
            return Collections.unmodifiableList(nested);
        }
        return value;
    }
}
