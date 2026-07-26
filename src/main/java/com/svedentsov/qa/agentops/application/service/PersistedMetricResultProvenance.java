package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;

import java.util.LinkedHashMap;
import java.util.Map;

final class PersistedMetricResultProvenance {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private PersistedMetricResultProvenance() {
    }

    static Map<String, Object> copyOf(Json provenance) {
        if (provenance == null) {
            return new LinkedHashMap<>();
        }
        try {
            return new LinkedHashMap<>(OBJECT_MAPPER.readValue(provenance.asString(), MAP_TYPE));
        } catch (Exception ignored) {
            return new LinkedHashMap<>();
        }
    }
}
