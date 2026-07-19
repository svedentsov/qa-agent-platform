package com.svedentsov.qa.orchestration.improvement.codec;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;

import java.util.List;
import java.util.Map;

/** One JSON boundary shared by improvement features; domain services do not parse JSON themselves. */
public final class ImprovementJsonCodec {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> MAP_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private ImprovementJsonCodec() {
    }

    public static String write(Object value, ObjectMapper objectMapper) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize improvement JSON", error);
        }
    }

    public static Map<String, Object> readObject(String json, ObjectMapper objectMapper) {
        if (empty(json, "{}")) {
            return Map.of();
        }
        try {
            return ImprovementContractValues.immutableMap(objectMapper.readValue(json, MAP_TYPE));
        } catch (JsonProcessingException error) {
            return Map.of();
        }
    }

    public static List<Map<String, Object>> readMapList(String json, ObjectMapper objectMapper) {
        if (empty(json, "[]")) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, MAP_LIST_TYPE).stream()
                    .map(ImprovementContractValues::immutableMap)
                    .toList();
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }

    public static List<String> readStringList(String json, ObjectMapper objectMapper) {
        if (empty(json, "[]")) {
            return List.of();
        }
        try {
            return List.copyOf(objectMapper.readValue(json, STRING_LIST_TYPE));
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }

    public static <T> T read(String json, Class<T> type, T fallback, ObjectMapper objectMapper) {
        if (empty(json, "{}")) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException error) {
            return fallback;
        }
    }

    public static <T> T read(String json, TypeReference<T> type, T fallback, ObjectMapper objectMapper) {
        if (empty(json, "{}")) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException error) {
            return fallback;
        }
    }

    private static boolean empty(String json, String emptyValue) {
        return json == null || json.isBlank() || emptyValue.equals(json.trim());
    }
}
