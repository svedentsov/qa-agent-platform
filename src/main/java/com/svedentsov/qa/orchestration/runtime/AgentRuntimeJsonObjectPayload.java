package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;

import java.util.Map;

/**
 * Единая точка чтения сохраненной/API JSON-полезной нагрузки, которая по контракту должна быть объектом.
 *
 * <p>Map остается транспортным форматом на JSON-границах, но проверка корневого типа
 * централизована: массив, строка, число или JSON null не проходят как валидная полезная нагрузка агентской среды.</p>
 */
public final class AgentRuntimeJsonObjectPayload {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final ObjectMapper DEFAULT_OBJECT_MAPPER = new ObjectMapper();

    private AgentRuntimeJsonObjectPayload() {
    }

    public static Map<String, Object> parseOrEmpty(String raw, ObjectMapper objectMapper)
            throws JsonProcessingException {
        if (!AgentRuntimeRequestInputValues.hasText(raw)) {
            return Map.of();
        }
        ObjectMapper mapper = objectMapper == null ? DEFAULT_OBJECT_MAPPER : objectMapper;
        JsonNode root = mapper.readTree(raw);
        if (root == null || root.isNull() || !root.isObject()) {
            throw objectRequired(root);
        }
        Map<String, Object> parsed = mapper.convertValue(root, MAP_TYPE);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(parsed == null ? Map.of() : parsed);
    }

    private static MismatchedInputException objectRequired(JsonNode root) {
        String nodeType = root == null ? "NULL" : root.getNodeType().name();
        return MismatchedInputException.from(
                (JsonParser) null,
                Map.class,
                "Полезная нагрузка JSON должна быть объектом, получен тип " + nodeType
        );
    }
}
