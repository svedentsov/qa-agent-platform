package com.svedentsov.qa.orchestration.memory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Experience JSON, используемый в контуре памяти опыта агентов.
 */
public final class AgentExperienceJson {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private AgentExperienceJson() {
    }

    public static Map<String, Object> parseObject(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(objectMapper.readValue(json, MAP_TYPE));
        } catch (JsonProcessingException error) {
            return Map.of();
        }
    }

    public static List<String> parseStringList(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return List.of();
        }
        try {
            return List.copyOf(objectMapper.readValue(json, STRING_LIST_TYPE));
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }

    public static String toObjectJson(Map<String, Object> value, ObjectMapper objectMapper) {
        try {
            return objectMapper.writeValueAsString(AgentRuntimeRedactor.redactNullableMap(value == null ? Map.of() : value));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize experience JSON", error);
        }
    }

    public static String toStringListJson(List<String> value, ObjectMapper objectMapper) {
        try {
            return objectMapper.writeValueAsString(value == null ? List.of() : value.stream()
                    .map(AgentRuntimeRedactor::redactText)
                    .toList());
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize experience JSON list", error);
        }
    }
}
