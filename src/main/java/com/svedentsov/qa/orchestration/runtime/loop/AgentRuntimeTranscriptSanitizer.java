package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Чистит видимую провайдеру историю наблюдений перед очередным обращением к модели.
 *
 * <p>Санитайзер исправляет null/битые наблюдения, неправильные роли сообщений и пустые идентификаторы вызовов инструментов
 * так, чтобы провайдер получил валидную стенограмму, а трасса агентской среды сохранила факт
 * ремонта через коды восстановления.</p>
 */
@Component
public class AgentRuntimeTranscriptSanitizer {

    public SanitizationResult sanitize(AgentRuntimeState state) {
        if (state == null || state.observations().isEmpty()) {
            return new SanitizationResult(state, false, List.of(), 0, 0);
        }
        List<AgentRuntimeObservation> sanitized = new ArrayList<>();
        List<String> repairCodes = new ArrayList<>();
        for (int index = 0; index < state.observations().size(); index++) {
            sanitized.add(sanitizeObservation(state.observations().get(index), index, repairCodes));
        }
        boolean repaired = !repairCodes.isEmpty();
        AgentRuntimeState sanitizedState = repaired
                ? new AgentRuntimeState(state.request(), state.context(), state.catalog(), sanitized, state.iteration())
                : state;
        return new SanitizationResult(
                sanitizedState,
                repaired,
                repairCodes.stream().distinct().toList(),
                state.observations().size(),
                sanitized.size()
        );
    }

    private AgentRuntimeObservation sanitizeObservation(
            AgentRuntimeObservation observation,
            int index,
            List<String> repairCodes
    ) {
        if (observation == null) {
            repairCodes.add("null_observation");
            return new AgentRuntimeObservation(
                    "runtime",
                    AgentRuntimeObservation.Status.FAILURE,
                    "Пустое наблюдение удалено из истории, видимой провайдеру.",
                    AgentRuntimeTranscriptRepairDetails.nullObservation().toMap(),
                    "tool",
                    "runtime",
                    "Пустое наблюдение удалено из истории, видимой провайдеру.",
                    "Пустое наблюдение удалено из истории, видимой провайдеру."
            );
        }
        String role = safeText(observation.messageRole());
        if (!"tool".equals(role)) {
            repairCodes.add("invalid_observation_role");
            role = "tool";
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        if (requiresProviderToolCallId(details)
                && isBlank(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID))) {
            repairCodes.add("missing_tool_call_id");
            details.put(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID, "runtime-repaired-" + index);
            details.put("providerToolCallIdRepaired", true);
        }
        if (hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID))
                && !hasProviderToolOrigin(details)) {
            repairCodes.add("orphan_provider_tool_result");
            details.put("providerToolResultOrphaned", true);
            details.put("providerToolResultReplaySafe", false);
            details.put("providerToolResultRepair", "marked_as_orphan_without_raw_payload");
        }
        if (isInterruptedToolBatch(details)) {
            repairCodes.add("interrupted_tool_batch_tail");
            details.put("interruptedToolBatchTail", true);
            details.put("providerToolBatchCompletion", "interrupted");
            details.put("providerToolBatchReplaySafe", false);
        }
        String messageContent = safeContent(observation.messageContent(), repairCodes);
        String plannerContent = safeContent(observation.plannerMessageContent(), repairCodes);
        if (messageContent.isBlank()) {
            repairCodes.add("empty_message_content");
            messageContent = "Наблюдение было пустым после санитарной обработки.";
        }
        if (plannerContent.isBlank()) {
            plannerContent = messageContent;
        }
        if (detailsChanged(details, observation.details())
                || !role.equals(observation.messageRole())
                || !messageContent.equals(observation.messageContent())
                || !plannerContent.equals(observation.plannerMessageContent())) {
            details.put("transcriptRepaired", true);
            return new AgentRuntimeObservation(
                    observation.capabilityName(),
                    observation.status(),
                    observation.summary(),
                    details,
                    role,
                    safeName(observation.messageName(), observation.capabilityName()),
                    messageContent,
                    plannerContent
            );
        }
        return observation;
    }

    private boolean requiresProviderToolCallId(Map<String, Object> details) {
        return hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME))
                || hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID))
                || hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID));
    }

    private boolean hasProviderToolOrigin(Map<String, Object> details) {
        return hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME))
                || hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID))
                || hasText(details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID));
    }

    private boolean isInterruptedToolBatch(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return false;
        }
        if (Boolean.TRUE.equals(details.get("toolBatchInterrupted"))) {
            return true;
        }
        Integer expected = intValue(details.get("toolBatchExpectedCount"));
        Integer observed = intValue(details.get("toolBatchObservedCount"));
        return expected != null && observed != null && expected > observed;
    }

    private Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean detailsChanged(Map<String, Object> current, Map<String, Object> original) {
        return !current.equals(original == null ? Map.of() : original);
    }

    private String safeName(String name, String fallback) {
        String value = safeText(name);
        if (!value.isBlank()) {
            return value;
        }
        value = safeText(fallback);
        return value.isBlank() ? "runtime" : value;
    }

    private String safeContent(String value, List<String> repairCodes) {
        String safe = safeText(value);
        String withoutControls = safe.replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", "");
        if (!withoutControls.equals(safe)) {
            repairCodes.add("control_chars_removed");
        }
        return withoutControls.trim();
    }

    private String safeText(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private boolean hasText(Object value) {
        return !isBlank(value);
    }

    private boolean isBlank(Object value) {
        return value == null || value.toString().isBlank();
    }

    /**
     * Хранит компактный набор данных Sanitization Result, передаваемый внутри контура диалогового цикла agent runtime.
     */
    public record SanitizationResult(
            AgentRuntimeState state,
            boolean repaired,
            List<String> repairCodes,
            int originalObservationCount,
            int sanitizedObservationCount
    ) {

        public Map<String, Object> traceDetails() {
            return AgentRuntimeTranscriptRepairDetails
                    .traceResult(repaired, repairCodes, originalObservationCount, sanitizedObservationCount)
                    .toMap();
        }
    }
}
