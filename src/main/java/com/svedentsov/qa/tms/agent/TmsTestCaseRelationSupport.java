package com.svedentsov.qa.tms.agent;

import com.svedentsov.qa.agent.AgentContext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class TmsTestCaseRelationSupport {

    private TmsTestCaseRelationSupport() {
    }

    static boolean canHandle(AgentContext context, String agentName) {
        Map<String, Object> payload = payload(context);
        Object requestedAgent = payload.get("requestedAgent");
        if (agentName.equals(String.valueOf(requestedAgent))) {
            return true;
        }
        if (Boolean.TRUE.equals(payload.get("explicitAgentCall"))) {
            return true;
        }
        Object dryRun = payload.get("dryRun");
        if (dryRun instanceof Boolean bool && bool) {
            return true;
        }
        if (dryRun instanceof String text && Boolean.parseBoolean(text)) {
            return true;
        }
        return hasText(payload.get("query"))
                || hasText(payload.get("task"))
                || hasText(payload.get("question"))
                || hasText(payload.get("userQuery"));
    }

    static Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> listOfMaps(Object value) {
        if (!(value instanceof Collection<?> collection)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : collection) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> copy = new LinkedHashMap<>();
                map.forEach((key, nestedValue) -> copy.put(String.valueOf(key), nestedValue));
                result.add(copy);
            }
        }
        return result;
    }

    static String text(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    static String firstText(Map<String, Object> map, String... keys) {
        if (keys == null) {
            return "";
        }
        for (String key : keys) {
            String value = text(map, key);
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    static String id(Map<String, Object> testCase) {
        return firstText(testCase, "id", "key", "testCaseId", "externalId");
    }

    static String title(Map<String, Object> testCase) {
        return firstText(testCase, "title", "name", "testName");
    }

    static Set<String> tokens(Object... values) {
        Set<String> result = new LinkedHashSet<>();
        if (values == null) {
            return result;
        }
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            if (value instanceof Collection<?> collection) {
                collection.forEach(item -> result.addAll(tokens(item)));
                continue;
            }
            String normalized = String.valueOf(value).toLowerCase(Locale.ROOT);
            for (String part : normalized.split("[^\\p{L}\\p{N}_-]+")) {
                String token = part.trim();
                if (token.length() >= 3) {
                    result.add(token);
                }
            }
        }
        return result;
    }

    static Set<String> testCaseTokens(Map<String, Object> testCase) {
        return tokens(
                testCase.get("title"),
                testCase.get("name"),
                testCase.get("description"),
                testCase.get("tags"),
                testCase.get("requirements"),
                testCase.get("module"),
                testCase.get("component"),
                testCase.get("feature")
        );
    }

    static double overlapScore(Set<String> left, Set<String> right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) {
            return 0.0;
        }
        Set<String> intersection = new LinkedHashSet<>(left);
        intersection.retainAll(right);
        Set<String> union = new LinkedHashSet<>(left);
        union.addAll(right);
        return union.isEmpty() ? 0.0 : ((double) intersection.size()) / union.size();
    }

    static List<String> sharedSignals(Set<String> left, Set<String> right) {
        if (left == null || right == null) {
            return List.of();
        }
        Set<String> intersection = new LinkedHashSet<>(left);
        intersection.retainAll(right);
        return intersection.stream().limit(8).collect(Collectors.toList());
    }

    private static boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }
}
