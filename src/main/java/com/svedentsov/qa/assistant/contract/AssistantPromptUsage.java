package com.svedentsov.qa.assistant.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Snapshot of a user prompt applied to one assistant turn. */
public record AssistantPromptUsage(
        UUID promptId,
        String promptName,
        Map<String, Object> variables,
        String renderedContentHash,
        String insertMode
) {
    public AssistantPromptUsage {
        variables = immutableVariables(variables);
    }

    private static Map<String, Object> immutableVariables(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableJsonValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            List<Object> snapshot = new ArrayList<>(list.size());
            list.forEach(item -> snapshot.add(immutableJsonValue(item)));
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
