package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ArtifactJsonMapper {

    private final ObjectMapper objectMapper;

    public Json toJson(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value == null ? Map.of() : value));
        } catch (Exception error) {
            throw new IllegalArgumentException("Не удалось сериализовать JSON артефакта", error);
        }
    }

    public Map<String, Object> toMap(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    public Object toObject(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json.asString(), Object.class);
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    public List<Object> toList(Json json) {
        Object value = toObject(json);
        if (value instanceof List<?> list) {
            return (List<Object>) list;
        }
        return List.of();
    }
}
