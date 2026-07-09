package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.shared.processing.PiiRedactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Описывает вложенный компонент Planner Prompt Sanitizer, используемый в контуре безопасности агентского workflow.
 */
@Component
@RequiredArgsConstructor
public class PlannerPromptSanitizer {

    public static final String TRUST_BOUNDARY = "UNTRUSTED_USER_OR_REFERENCE_TEXT";
    public static final String TRUST_BOUNDARY_KEY = "trustBoundary";

    private static final int MAX_STRING_CHARS = 4_000;
    private static final String REDACTED_SECRET = "[REDACTED_SECRET]";
    private static final String REDACTED_IDENTITY = "[REDACTED_IDENTITY]";
    private static final Set<String> UNTRUSTED_KEYS = Set.of(
            "query",
            "context",
            "history",
            "knowledgecontext",
            "summary",
            "snippets",
            "text",
            "content"
    );

    private final PiiRedactionService piiRedactionService;

    public SanitizedPlannerInput sanitize(String goal, Map<String, Object> context) {
        SanitizationCollector collector = new SanitizationCollector();
        String sanitizedGoal = markUntrusted(redactString(truncate(goal, "goal", collector), "goal", collector), collector, "goal");
        Map<String, Object> sanitizedContext = sanitizeContext(context, collector);
        return new SanitizedPlannerInput(
                sanitizedGoal,
                sanitizedContext,
                new SanitizationReport(
                        List.copyOf(collector.redactedFields),
                        List.copyOf(collector.untrustedFields),
                        piiRedactionService.isEnabled()
                )
        );
    }

    private Map<String, Object> sanitizeContext(Map<String, Object> context, SanitizationCollector collector) {
        if (context == null || context.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        context.forEach((key, value) -> result.put(key, sanitizeValue(key, value, key, collector, isUntrustedKey(key))));
        return result;
    }

    private Object sanitizeValue(
            String key,
            Object value,
            String path,
            SanitizationCollector collector,
            boolean untrusted
    ) {
        if (value == null) {
            return null;
        }
        if (isSecretKey(key)) {
            collector.redactedFields.add(path);
            return REDACTED_SECRET;
        }
        if (isIdentityKey(key)) {
            collector.redactedFields.add(path);
            return REDACTED_IDENTITY;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sanitized = new LinkedHashMap<>();
            if (untrusted) {
                sanitized.put(TRUST_BOUNDARY_KEY, TRUST_BOUNDARY);
                collector.untrustedFields.add(path);
            }
            map.forEach((rawKey, nestedValue) -> {
                String nestedKey = Objects.toString(rawKey, "");
                String nestedPath = path + "." + nestedKey;
                sanitized.put(nestedKey, sanitizeValue(
                        nestedKey,
                        nestedValue,
                        nestedPath,
                        collector,
                        untrusted || isUntrustedKey(nestedKey)
                ));
            });
            return sanitized;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> sanitized = new ArrayList<>();
            int index = 0;
            for (Object nestedValue : collection) {
                sanitized.add(sanitizeValue(key, nestedValue, path + "[" + index + "]", collector, untrusted));
                index++;
            }
            return sanitized;
        }
        if (value instanceof String string) {
            String redacted = redactString(truncate(string, path, collector), path, collector);
            return untrusted ? markUntrusted(redacted, collector, path) : redacted;
        }
        return value;
    }

    private String redactString(String value, String path, SanitizationCollector collector) {
        if (value == null) {
            return null;
        }
        String redacted = piiRedactionService.redact(value);
        if (!Objects.equals(value, redacted)) {
            collector.redactedFields.add(path);
        }
        return redacted;
    }

    private String truncate(String value, String path, SanitizationCollector collector) {
        if (value == null || value.length() <= MAX_STRING_CHARS) {
            return value;
        }
        collector.redactedFields.add(path);
        return value.substring(0, MAX_STRING_CHARS) + "\n[TRUNCATED]";
    }

    private String markUntrusted(String value, SanitizationCollector collector, String path) {
        if (value == null || value.startsWith("[" + TRUST_BOUNDARY + "]")) {
            return value;
        }
        collector.untrustedFields.add(path);
        return "[" + TRUST_BOUNDARY + "]\n" + value;
    }

    private boolean isUntrustedKey(String key) {
        return key != null && UNTRUSTED_KEYS.contains(key.toLowerCase(Locale.ROOT));
    }

    private boolean isSecretKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        return normalized.contains("password")
                || normalized.contains("secret")
                || normalized.contains("token")
                || normalized.contains("apikey")
                || normalized.contains("authorization")
                || normalized.contains("cookie")
                || normalized.contains("credential")
                || normalized.contains("privatekey")
                || normalized.contains("connectionstring");
    }

    private boolean isIdentityKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        return normalized.equals("username") || normalized.equals("userid") || normalized.equals("email");
    }

    /**
     * Накапливает промежуточные данные Sanitization Collector в контуре безопасности агентского workflow.
     */
    private static class SanitizationCollector {
        private final List<String> redactedFields = new ArrayList<>();
        private final List<String> untrustedFields = new ArrayList<>();
    }

    /**
     * Хранит компактный набор данных Sanitized Planner Input, передаваемый внутри контура безопасности агентского workflow.
     */
    public record SanitizedPlannerInput(
            String goal,
            Map<String, Object> context,
            SanitizationReport report
    ) {
    }

    /**
     * Хранит компактный набор данных Sanitization Report, передаваемый внутри контура безопасности агентского workflow.
     */
    public record SanitizationReport(
            List<String> redactedFields,
            List<String> untrustedFields,
            boolean piiRedactionEnabled
    ) {
    }
}
