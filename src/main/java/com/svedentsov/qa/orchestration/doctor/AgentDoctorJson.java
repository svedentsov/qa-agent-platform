package com.svedentsov.qa.orchestration.doctor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Doctor JSON, используемый в контуре диагностики Agent Doctor.
 */
final class AgentDoctorJson {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> MAP_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private AgentDoctorJson() {
    }

    static String toJson(Object value, ObjectMapper objectMapper) {
        try {
            Object safe = value instanceof Map<?, ?> map
                    ? AgentRuntimeRedactor.redactNullableMap((Map<String, Object>) map)
                    : value;
            return objectMapper.writeValueAsString(safe == null ? Map.of() : safe);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize doctor JSON", error);
        }
    }

    static Map<String, Object> parseObject(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(objectMapper.readValue(json, MAP_TYPE));
        } catch (JsonProcessingException error) {
            return Map.of();
        }
    }

    static List<Map<String, Object>> parseMapList(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, MAP_LIST_TYPE).stream()
                    .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                    .toList();
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }

    static List<String> parseStringList(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return List.of();
        }
        try {
            return List.copyOf(objectMapper.readValue(json, STRING_LIST_TYPE));
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }
}
