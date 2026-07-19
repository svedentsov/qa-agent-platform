package com.svedentsov.qa.orchestration.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.codec.ImprovementJsonCodec;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Experience JSON, используемый в контуре памяти опыта агентов.
 */
public final class AgentExperienceJson {

    private AgentExperienceJson() {
    }

    public static Map<String, Object> parseObject(String json, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.readObject(json, objectMapper);
    }

    public static List<String> parseStringList(String json, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.readStringList(json, objectMapper);
    }

    public static String toObjectJson(Map<String, Object> value, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.write(
                AgentRuntimeRedactor.redactNullableMap(value == null ? Map.of() : value), objectMapper);
    }

    public static String toStringListJson(List<String> value, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.write(value == null ? List.of() : value.stream()
                .map(AgentRuntimeRedactor::redactText)
                .toList(), objectMapper);
    }
}
