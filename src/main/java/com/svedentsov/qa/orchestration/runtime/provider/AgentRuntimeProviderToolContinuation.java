package com.svedentsov.qa.orchestration.runtime.provider;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Полезная нагрузка продолжения с состоянием для нативных вызовов инструментов провайдера.
 *
 * <p>API ответов OpenAI ожидает, что результат выполненного вызова инструмента будет
 * возвращен как элемент {@code function_call_output}. Эта запись изолирует
 * специфичный для провайдера JSON-элемент и компактную выходную полезную нагрузку от фабрики запросов.</p>
 */
public record AgentRuntimeProviderToolContinuation(
        String previousResponseId,
        List<Map<String, Object>> inputItems
) {

    private static final int MAX_PROVIDER_TOOL_OUTPUT_CHARS = 16_000;

    public AgentRuntimeProviderToolContinuation {
        previousResponseId = previousResponseId == null ? "" : previousResponseId;
        inputItems = inputItems == null
                ? List.of()
                : inputItems.stream()
                .map(AgentRuntimeProviderToolContinuation::immutableItem)
                .toList();
    }

    public static Optional<AgentRuntimeProviderToolContinuation> from(AgentRuntimeState state, ObjectMapper objectMapper) {
        if (state == null || state.observations().isEmpty()) {
            return Optional.empty();
        }
        for (int index = state.observations().size() - 1; index >= 0; index--) {
            AgentRuntimeObservation observation = state.observations().get(index);
            Map<String, Object> details = observation == null ? Map.of() : observation.details();
            String previousResponseId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                    details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID)
            );
            String providerToolCallId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                    details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID)
            );
            if (!hasText(previousResponseId) || !hasText(providerToolCallId)) {
                continue;
            }
            return Optional.of(new AgentRuntimeProviderToolContinuation(
                    previousResponseId,
                    List.of(inputItem(providerToolCallId, providerToolOutput(observation, objectMapper)))
            ));
        }
        return Optional.empty();
    }

    private static Map<String, Object> inputItem(String providerToolCallId, String output) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "function_call_output");
        item.put("call_id", providerToolCallId);
        item.put("output", output);
        return item;
    }

    private static String providerToolOutput(AgentRuntimeObservation observation, ObjectMapper objectMapper) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("capabilityName", observation == null ? "" : observation.capabilityName());
        payload.put("status", observation == null || observation.status() == null ? "" : observation.status().name());
        payload.put("summary", observation == null ? "" : observation.summary());
        payload.put("content", abbreviateProviderToolOutput(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                observation == null ? null : observation.plannerMessageContent(),
                observation == null ? null : observation.messageContent(),
                observation == null ? null : observation.summary()
        )));
        if (objectMapper == null) {
            return abbreviateProviderToolOutput(observation == null ? "" : observation.summary());
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException error) {
            return abbreviateProviderToolOutput(observation == null ? "" : observation.summary());
        }
    }

    private static String abbreviateProviderToolOutput(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= MAX_PROVIDER_TOOL_OUTPUT_CHARS) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_PROVIDER_TOOL_OUTPUT_CHARS) + "...";
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static Map<String, Object> immutableItem(Map<String, Object> item) {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(item);
    }
}
