package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Наблюдение после исполнения одного действия агентской среды.
 *
 * <p>Observation возвращается в {@link AgentConversationLoop}, добавляется в
 * историю планировщика и попадает в трассу/траекторию/UI. Конструктор выполняет
 * редактирование текста и деталей, поэтому сырые секреты и большие выходные данные не
 * должны обходить этот тип.</p>
 */
public record AgentRuntimeObservation(
        String capabilityName,
        Status status,
        String summary,
        Map<String, Object> details,
        String messageRole,
        String messageName,
        String messageContent,
        String plannerMessageContent
) {

    /**
     * Перечисляет допустимые значения Status для контура agent runtime.
     */
    public enum Status {
        SUCCESS,
        FAILURE,
        UNSUPPORTED,
        PENDING_APPROVAL
    }

    public AgentRuntimeObservation(
            String capabilityName,
            Status status,
            String summary,
            Map<String, Object> details
    ) {
        this(capabilityName, status, summary, details, "tool", capabilityName, summary, summary);
    }

    public AgentRuntimeObservation(
            String capabilityName,
            Status status,
            String summary,
            Map<String, Object> details,
            String messageRole,
            String messageName,
            String messageContent
    ) {
        this(capabilityName, status, summary, details, messageRole, messageName, messageContent, messageContent);
    }

    public AgentRuntimeObservation {
        capabilityName = capabilityName == null || capabilityName.isBlank()
                ? "runtime"
                : AgentRuntimeRedactor.redactText(capabilityName);
        status = status == null ? Status.FAILURE : status;
        summary = AgentRuntimeRedactor.redactText(summary);
        details = AgentRuntimeRedactor.redactMap(details);
        messageRole = messageRole == null || messageRole.isBlank()
                ? "tool"
                : AgentRuntimeRedactor.redactText(messageRole);
        messageName = messageName == null || messageName.isBlank()
                ? capabilityName
                : AgentRuntimeRedactor.redactText(messageName);
        messageContent = AgentRuntimeRedactor.redactText(messageContent == null || messageContent.isBlank() ? summary : messageContent);
        plannerMessageContent = plannerMessageContent == null || plannerMessageContent.isBlank()
                ? messageContent
                : AgentRuntimeRedactor.redactText(plannerMessageContent);
    }

    public static AgentRuntimeObservation unsupported(String capabilityName, String summary) {
        return new AgentRuntimeObservation(
                capabilityName,
                Status.UNSUPPORTED,
                summary,
                AgentRuntimeUnsupportedObservationDetails.markUnsupported().toMap()
        );
    }

    public Map<String, Object> messageLike() {
        return messageLike(messageContent);
    }

    public Map<String, Object> plannerMessageLike() {
        return messageLike(plannerMessageContent);
    }

    private Map<String, Object> messageLike(String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", messageRole);
        message.put("name", messageName);
        message.put("content", content);
        putProviderMetadata(
                message,
                AgentRuntimeProviderToolCallMetadata.MESSAGE_TOOL_CALL_ID,
                details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID)
        );
        putProviderMetadata(
                message,
                AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME,
                details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME)
        );
        putProviderMetadata(
                message,
                AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID,
                details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID)
        );
        putProviderMetadata(
                message,
                AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID,
                details.get(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID)
        );
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(message);
    }

    private static void putProviderMetadata(Map<String, Object> message, String key, Object value) {
        String normalized = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        normalized = normalized == null ? null : normalized.trim();
        if (normalized != null && !normalized.isBlank()) {
            message.put(key, normalized);
        }
    }
}
