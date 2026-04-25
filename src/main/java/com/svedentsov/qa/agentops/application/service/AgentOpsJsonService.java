package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AgentOpsJsonService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public Json toJson(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize AgentOps JSON payload", e);
        }
    }

    public Map<String, Object> toMap(Json json) {
        if (json == null) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json.asString(), MAP_TYPE);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse AgentOps JSON map", e);
        }
    }

    public List<String> toStringList(Json json) {
        if (json == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json.asString(), STRING_LIST_TYPE);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse AgentOps JSON string list", e);
        }
    }

    public <T> T read(Json json, TypeReference<T> typeReference, T fallback) {
        if (json == null) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json.asString(), typeReference);
        } catch (Exception e) {
            return fallback;
        }
    }

    public <T> Mono<T> readMono(Json json, TypeReference<T> typeReference, T fallback) {
        return Mono.fromCallable(() -> read(json, typeReference, fallback));
    }
}
