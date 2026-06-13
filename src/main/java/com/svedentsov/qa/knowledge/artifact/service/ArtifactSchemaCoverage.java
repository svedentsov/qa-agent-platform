package com.svedentsov.qa.knowledge.artifact.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ArtifactSchemaCoverage {

    private static final List<String> OUTPUT_SCHEMA_KEYS = List.of(
            "payloadSchema",
            "artifactSchema",
            "jsonSchema",
            "schema",
            "payload"
    );

    private ArtifactSchemaCoverage() {
    }

    static boolean hasUsablePayloadSchema(Map<String, Object> schema) {
        return propertyCount(schema) > 0;
    }

    static int propertyCount(Map<String, Object> schema) {
        return mapValue(schema == null ? null : schema.get("properties")).size();
    }

    static Map<String, Object> outputContractPayloadSchema(Map<String, Object> outputContract) {
        if (outputContract == null || outputContract.isEmpty()) {
            return Map.of();
        }
        for (String key : OUTPUT_SCHEMA_KEYS) {
            Map<String, Object> nestedSchema = mapValue(outputContract.get(key));
            if (!nestedSchema.isEmpty()) {
                return nestedSchema;
            }
        }
        if (hasUsablePayloadSchema(outputContract)
                || outputContract.containsKey("required")
                || "object".equals(valueAsString(outputContract.get("type"), ""))) {
            return outputContract;
        }
        return Map.of();
    }

    static boolean hasOutputContractPayloadSchema(Map<String, Object> outputContract) {
        return !outputContractPayloadSchema(outputContract).isEmpty();
    }

    static Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, mapValue) -> result.put(String.valueOf(key), mapValue));
            return result;
        }
        return Map.of();
    }

    static String valueAsString(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }
}
