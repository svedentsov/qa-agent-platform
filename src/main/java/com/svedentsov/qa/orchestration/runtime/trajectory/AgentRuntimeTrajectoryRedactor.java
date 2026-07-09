package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Скрывает чувствительные поля и значения в артефактах runtime-траектории.
 */
final class AgentRuntimeTrajectoryRedactor {

    List<Map<String, Object>> redactTrace(List<Map<String, Object>> trace) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> event : trace) {
            Object redacted = AgentRuntimeRedactor.redactValue(event);
            if (redacted instanceof Map<?, ?> map) {
                result.add(AgentRuntimeImmutableMaps.copyStringKeys(map));
            }
        }
        return List.copyOf(result);
    }

    String sensitiveValueSample(Object... values) {
        for (Object value : values) {
            String sample = sensitiveValueSample(null, value);
            if (sample != null) {
                return sample.length() > 120 ? sample.substring(0, 120) + "..." : sample;
            }
        }
        return null;
    }

    private String sensitiveValueSample(String key, Object value) {
        if (value == null) {
            return null;
        }
        Object redactedByKey = key == null ? value : AgentRuntimeRedactor.redactValue(key, value);
        if (redactedByKey != value && !String.valueOf(redactedByKey).equals(String.valueOf(value))) {
            return String.valueOf(redactedByKey);
        }
        if (value instanceof String text) {
            String redacted = AgentRuntimeRedactor.redactText(text);
            return redacted.equals(text.trim()) ? null : redacted;
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String nestedKey = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(entry.getKey());
                String sample = sensitiveValueSample(nestedKey, entry.getValue());
                if (sample != null) {
                    return sample;
                }
            }
            return null;
        }
        if (value instanceof Collection<?> collection) {
            for (Object nested : collection) {
                String sample = sensitiveValueSample(null, nested);
                if (sample != null) {
                    return sample;
                }
            }
        }
        return null;
    }
}
