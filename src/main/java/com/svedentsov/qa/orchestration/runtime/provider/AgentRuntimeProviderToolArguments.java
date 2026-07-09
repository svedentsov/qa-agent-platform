package com.svedentsov.qa.orchestration.runtime.provider;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;

import java.util.Map;

/**
 * Нормализует аргументы нативного вызова инструмента провайдера в неизменяемый снимок решения агентской среды.
 *
 * <p>Граница остается JSON-подобной, но чтение строкового JSON, конвертация объектного узла и сигналы восстановления
 * для некорректных аргументов больше не дублируются внутри адаптера вызовов инструментов провайдера.</p>
 */
public final class AgentRuntimeProviderToolArguments {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private AgentRuntimeProviderToolArguments() {
    }

    public static Map<String, Object> from(
            ObjectMapper objectMapper,
            JsonNode argumentsNode,
            String providerToolCallId,
            String providerToolName
    ) {
        if (argumentsNode == null || argumentsNode.isNull()) {
            return Map.of();
        }
        ObjectMapper mapper = objectMapper == null ? new ObjectMapper() : objectMapper;
        if (argumentsNode.isTextual()) {
            String raw = argumentsNode.asText();
            if (raw == null || raw.isBlank()) {
                return Map.of();
            }
            try {
                JsonNode parsed = mapper.readTree(raw);
                if (parsed == null || parsed.isNull() || !parsed.isObject()) {
                    throw objectRequiredRepair(providerToolCallId, providerToolName, parsed == null ? "NULL" : parsed.getNodeType().name());
                }
                return objectMap(mapper, parsed);
            } catch (JsonProcessingException error) {
                throw repair(
                        "Планировщик вернул нативный вызов инструмента провайдера с некорректным JSON аргументов.",
                        AgentRuntimeProviderToolRepairDetails
                                .invalidArguments(providerToolCallId, providerToolName, raw.length())
                                .toMap()
                );
            }
        }
        if (argumentsNode.isObject()) {
            return objectMap(mapper, argumentsNode);
        }
        throw objectRequiredRepair(providerToolCallId, providerToolName, argumentsNode.getNodeType().name());
    }

    private static Map<String, Object> objectMap(ObjectMapper mapper, JsonNode objectNode) {
        Map<String, Object> converted = mapper.convertValue(objectNode, MAP_TYPE);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(converted);
    }

    private static AgentRuntimePlannerRepairException objectRequiredRepair(
            String providerToolCallId,
            String providerToolName,
            String argumentNodeType
    ) {
        return repair(
                "Планировщик вернул аргументы нативного вызова инструмента провайдера не в виде JSON-объекта.",
                AgentRuntimeProviderToolRepairDetails
                        .argumentsObjectRequired(providerToolCallId, providerToolName, argumentNodeType)
                        .toMap()
        );
    }

    private static AgentRuntimePlannerRepairException repair(String summary, Map<String, Object> details) {
        return new AgentRuntimePlannerRepairException(summary, details);
    }
}
