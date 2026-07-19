package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Формирует стабильное описание возможности для наблюдений агентской среды.
 *
 * <p>Класс держит контракт ключей в одном месте, чтобы исполнитель не смешивал
 * выполнение действия с сериализацией диагностических деталей.</p>
 */
public record AgentRuntimeCapabilityDetails(AgentCapability capability, boolean includeDescriptionFields) {

    public static AgentRuntimeCapabilityDetails searchMatch(AgentCapability capability) {
        return new AgentRuntimeCapabilityDetails(capability, false);
    }

    public static AgentRuntimeCapabilityDetails description(AgentCapability capability) {
        return new AgentRuntimeCapabilityDetails(capability, true);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", redact(capability.name()));
        details.put("type", capability.type().name());
        details.put("description", redact(includeDescriptionFields
                ? capability.description()
                : compact(capability.description(), 160)));
        details.put("requiresApproval", capability.requiresApproval());
        details.put("available", capability.availability().isAvailable());
        details.put("coreVisible", capability.coreVisible());
        details.put("deferrable", capability.deferrable());
        details.put("tags", redactList(capability.tags()));
        if (includeDescriptionFields) {
            details.put("availabilityStatus", capability.availability().status().name());
            putIfPresent(details, "availabilityReason", redactNullable(capability.availability().reason()));
            putIfPresent(details, "requiredIntegration", redactNullable(capability.availability().requiredIntegration()));
            details.put("metadata", AgentRuntimeRedactor.redactNullableMap(
                    AgentRuntimeImmutableMaps.copyNestedNullableValues(capability.metadata())
            ));
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String redact(String value) {
        return AgentRuntimeRedactor.redactText(value);
    }

    private static String compact(String value, int maxCodePoints) {
        String normalized = value == null
                ? ""
                : value.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s+", " ").trim();
        if (normalized.codePointCount(0, normalized.length()) <= maxCodePoints) {
            return normalized;
        }
        return normalized.substring(0, normalized.offsetByCodePoints(0, maxCodePoints)) + "…";
    }

    private static String redactNullable(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }

    private static List<String> redactList(List<String> values) {
        return values == null ? List.of() : values.stream()
                .map(AgentRuntimeRedactor::redactText)
                .toList();
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
