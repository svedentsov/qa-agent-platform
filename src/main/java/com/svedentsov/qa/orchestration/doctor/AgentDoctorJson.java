package com.svedentsov.qa.orchestration.doctor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.codec.ImprovementJsonCodec;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Doctor JSON, используемый в контуре диагностики Agent Doctor.
 */
final class AgentDoctorJson {

    private AgentDoctorJson() {
    }

    static String toJson(Object value, ObjectMapper objectMapper) {
        Object safe = value instanceof Map<?, ?> map
                ? AgentRuntimeRedactor.redactNullableMap((Map<String, Object>) map)
                : value;
        return ImprovementJsonCodec.write(safe, objectMapper);
    }

    static Map<String, Object> parseObject(String json, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.readObject(json, objectMapper);
    }

    static List<Map<String, Object>> parseMapList(String json, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.readMapList(json, objectMapper);
    }

    static List<String> parseStringList(String json, ObjectMapper objectMapper) {
        return ImprovementJsonCodec.readStringList(json, objectMapper);
    }
}
