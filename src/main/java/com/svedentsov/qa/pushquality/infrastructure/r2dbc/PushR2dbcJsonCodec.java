package com.svedentsov.qa.pushquality.infrastructure.r2dbc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** PostgreSQL JSON codec with field-aware persistence failures. */
public final class PushR2dbcJsonCodec {

    private final ObjectMapper objectMapper;

    public PushR2dbcJsonCodec(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
    }

    public JsonNode read(Object raw, String field) {
        if (!(raw instanceof Json) && !(raw instanceof CharSequence)) {
            throw invalid(field, "JSON value is missing or has a wrong type");
        }
        String value = raw instanceof Json json
                ? json.asString()
                : raw.toString();
        try {
            JsonNode result = objectMapper.readTree(value);
            if (result == null || result.isNull()) {
                throw invalid(field, "JSON value must not be null");
            }
            return result;
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push Quality JSON is invalid: " + field,
                    error
            );
        }
    }

    public Json write(Object value, String field) {
        Objects.requireNonNull(value, field);
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize Push Quality JSON: " + field,
                    error
            );
        }
    }

    public List<String> readStringList(Object raw, String field) {
        JsonNode values = read(raw, field);
        if (!values.isArray()) {
            throw invalid(field, "JSON value must be an array");
        }
        List<String> result = new ArrayList<>(values.size());
        for (JsonNode value : values) {
            if (!value.isTextual()) {
                throw invalid(
                        field,
                        "JSON array must contain only strings"
                );
            }
            result.add(value.textValue());
        }
        return List.copyOf(result);
    }

    public <E extends Enum<E>> List<E> readEnumList(
            Object raw,
            Class<E> type,
            String field
    ) {
        return readStringList(raw, field).stream()
                .map(value -> enumValue(value, type, field))
                .toList();
    }

    static <E extends Enum<E>> E enumValue(
            String value,
            Class<E> type,
            String field
    ) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(field + " is invalid", error);
        }
    }

    private static IllegalStateException invalid(
            String field,
            String reason
    ) {
        return new IllegalStateException(field + ": " + reason);
    }
}
