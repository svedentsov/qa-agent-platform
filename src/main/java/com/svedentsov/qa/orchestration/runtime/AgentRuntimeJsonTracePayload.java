package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Читает JSON-трассу агентской среды как массив объектов событий.
 *
 * <p>Trace остается JSON/Map-структурой на границе хранения и API, но сервисы больше не
 * дублируют unchecked-десериализацию и отдельно не решают, является ли корень массивом.</p>
 */
public final class AgentRuntimeJsonTracePayload {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final ObjectMapper DEFAULT_OBJECT_MAPPER = new ObjectMapper();

    private AgentRuntimeJsonTracePayload() {
    }

    public static List<Map<String, Object>> parseOrThrow(String raw, ObjectMapper objectMapper)
            throws JsonProcessingException {
        if (!AgentRuntimeRequestInputValues.hasText(raw)) {
            return List.of();
        }
        ObjectMapper mapper = objectMapper == null ? DEFAULT_OBJECT_MAPPER : objectMapper;
        JsonNode root = mapper.readTree(raw);
        if (root == null || root.isNull() || !root.isArray()) {
            throw arrayRequired(root);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        int index = 0;
        for (JsonNode item : root) {
            if (item == null || item.isNull() || !item.isObject()) {
                throw itemObjectRequired(index, item);
            }
            Map<String, Object> converted = mapper.convertValue(item, MAP_TYPE);
            items.add(AgentRuntimeImmutableMaps.copyNestedNullableValues(converted == null ? Map.of() : converted));
            index++;
        }
        return List.copyOf(items);
    }

    public static List<Map<String, Object>> parseOrEmpty(String raw, ObjectMapper objectMapper) {
        try {
            return parseOrThrow(raw, objectMapper);
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }

    public static String writeRedacted(List<Map<String, Object>> trace, ObjectMapper objectMapper)
            throws JsonProcessingException {
        ObjectMapper mapper = objectMapper == null ? DEFAULT_OBJECT_MAPPER : objectMapper;
        return mapper.writeValueAsString(redactedCopy(trace));
    }

    public static List<Map<String, Object>> redactedCopy(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
                .map(AgentRuntimeRedactor::redactMap)
                .toList();
    }

    private static MismatchedInputException arrayRequired(JsonNode root) {
        String nodeType = root == null ? "NULL" : root.getNodeType().name();
        return MismatchedInputException.from(
                (JsonParser) null,
                List.class,
                "JSON-трасса должна быть массивом, получен тип " + nodeType
        );
    }

    private static MismatchedInputException itemObjectRequired(int index, JsonNode item) {
        String nodeType = item == null ? "NULL" : item.getNodeType().name();
        return MismatchedInputException.from(
                (JsonParser) null,
                Map.class,
                "Элемент JSON-трассы с индексом " + index + " должен быть объектом, получен тип " + nodeType
        );
    }
}
