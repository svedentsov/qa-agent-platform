package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали результата поиска в каталоге возможностей.
 */
public record AgentRuntimeCapabilitySearchDetails(
        String query,
        String type,
        String tag,
        List<AgentCapability> matches
) {

    public AgentRuntimeCapabilitySearchDetails {
        query = normalizeAndRedact(query);
        type = normalizeAndRedact(type);
        tag = normalizeAndRedact(tag);
        matches = List.copyOf(matches == null ? List.of() : matches);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "query", query);
        putIfPresent(details, "type", type);
        putIfPresent(details, "tag", tag);
        details.put("count", matches.size());
        details.put("matches", matches.stream()
                .map(AgentRuntimeCapabilityDetails::searchMatch)
                .map(AgentRuntimeCapabilityDetails::toMap)
                .toList());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeAndRedact(String value) {
        String normalized = normalize(value);
        return normalized == null ? null : AgentRuntimeRedactor.redactText(normalized);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
