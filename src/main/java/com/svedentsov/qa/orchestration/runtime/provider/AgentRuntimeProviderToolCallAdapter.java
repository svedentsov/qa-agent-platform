package com.svedentsov.qa.orchestration.runtime.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerDecisionDto;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimeProviderDecisionAdapter;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Преобразует нативные структуры вызова инструментов провайдера языковой модели в решение агентской среды.
 *
 * <p>Adapter принимает несколько распространенных форматов (`tool_calls`,
 * `function_call`, `output[]`) и сохраняет метаданные провайдера в аргументах
 * решения, чтобы исполнитель мог вернуть корректный результат инструмента.</p>
 */
@Component
public class AgentRuntimeProviderToolCallAdapter implements AgentRuntimeProviderDecisionAdapter {

    private final ObjectMapper objectMapper;

    public AgentRuntimeProviderToolCallAdapter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
    }

    public AgentRuntimePlannerDecisionDto providerNativeDecision(JsonNode root) {
        if (root == null || root.isNull()) {
            return null;
        }
        String providerResponseId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                textField(root, "response_id"),
                textField(root, "responseId"),
                textField(root, "id")
        );
        JsonNode toolCalls = providerToolCallsNode(root);
        if (toolCalls != null) {
            if (!toolCalls.isArray()) {
                throw repair(
                        "Планировщик вернул нативные вызовы инструментов провайдера не в виде массива.",
                        AgentRuntimeProviderToolRepairDetails
                                .toolCallsArrayRequired(toolCalls.getNodeType().name())
                                .toMap()
                );
            }
            return providerNativeToolCallsDecision(toolCalls, providerResponseId);
        }
        JsonNode output = root.get("output");
        if (output != null && output.isArray()) {
            List<JsonNode> calls = new java.util.ArrayList<>();
            output.forEach(item -> {
                if (looksLikeProviderToolCall(item)) {
                    calls.add(item);
                }
            });
            if (!calls.isEmpty()) {
                return providerNativeToolCallsDecision(calls, providerResponseId);
            }
        }
        if (looksLikeProviderToolCall(root)) {
            return providerNativeToolCallDecision(root, providerResponseId);
        }
        return null;
    }

    @Override
    public AgentRuntimePlannerDecisionDto adapt(JsonNode response) {
        return providerNativeDecision(response);
    }

    @Override
    public boolean supports(JsonNode response) {
        return response != null && response.isObject()
                && (providerToolCallsNode(response) != null
                || response.has("function_call")
                || response.has("functionCall")
                || response.has("function")
                || response.has("output"));
    }

    private AgentRuntimePlannerDecisionDto providerNativeToolCallsDecision(JsonNode toolCalls, String providerResponseId) {
        List<JsonNode> calls = new java.util.ArrayList<>();
        toolCalls.forEach(calls::add);
        return providerNativeToolCallsDecision(calls, providerResponseId);
    }

    private AgentRuntimePlannerDecisionDto providerNativeToolCallsDecision(List<JsonNode> toolCalls, String providerResponseId) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            throw repair(
                    "Планировщик вернул нативные вызовы инструментов провайдера без вызова инструмента.",
                    AgentRuntimeProviderToolRepairDetails.toolCallRequired().toMap()
            );
        }
        if (toolCalls.size() != 1) {
            throw repair(
                    "Планировщик вернул несколько нативных вызовов инструментов провайдера; агентский режим ожидает ровно одно решение на итерацию цикла.",
                    AgentRuntimeProviderToolRepairDetails.singleToolCallRequired(toolCalls.size()).toMap()
            );
        }
        return providerNativeToolCallDecision(toolCalls.get(0), providerResponseId);
    }

    private AgentRuntimePlannerDecisionDto providerNativeToolCallDecision(JsonNode toolCall, String fallbackProviderResponseId) {
        String providerToolType = textField(toolCall, "type");
        String providerToolCallId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                "function_call".equalsIgnoreCase(providerToolType) ? textField(toolCall, "call_id") : null,
                textField(toolCall, "tool_call_id"),
                textField(toolCall, "toolCallId"),
                textField(toolCall, "call_id"),
                textField(toolCall, "callId"),
                textField(toolCall, "id")
        );
        String providerResponseId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                textField(toolCall, "providerResponseId"),
                textField(toolCall, "response_id"),
                textField(toolCall, "responseId"),
                fallbackProviderResponseId
        );
        String providerResponseItemId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                textField(toolCall, "responseItemId"),
                textField(toolCall, "response_item_id"),
                textField(toolCall, "responseItemID"),
                "function_call".equalsIgnoreCase(providerToolType) ? textField(toolCall, "id") : null
        );
        String providerToolName = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                textField(child(toolCall, "function"), "name"),
                textField(child(toolCall, "functionCall"), "name"),
                textField(toolCall, "name")
        );
        if (!hasText(providerToolCallId)) {
            throw repair("Планировщик вернул нативный вызов инструмента провайдера без id.", providerToolRepairDetails(
                    "PROVIDER_TOOL_CALL_ID_REQUIRED",
                    providerToolCallId,
                    providerToolName
            ));
        }
        if (!hasText(providerToolName)) {
            throw repair("Планировщик вернул нативный вызов инструмента провайдера без имени функции.", providerToolRepairDetails(
                    "PROVIDER_TOOL_CALL_NAME_REQUIRED",
                    providerToolCallId,
                    providerToolName
            ));
        }
        AgentRuntimeDecisionType type = decisionType(providerToolName);
        AgentRuntimeProviderToolDecisionArguments arguments = AgentRuntimeProviderToolDecisionArguments
                .from(providerToolArguments(toolCall, providerToolCallId, providerToolName))
                .withProviderMetadata(new AgentRuntimeProviderToolCallMetadata(
                        true,
                        providerToolCallId,
                        type.name(),
                        providerResponseId,
                        providerResponseItemId
                ));
        String target = arguments.target(type);
        String rationale = arguments.rationale("Нативный вызов инструмента провайдера " + providerToolCallId);
        return new AgentRuntimePlannerDecisionDto(type.name(), target, arguments.toMap(), rationale);
    }

    private JsonNode providerToolCallsNode(JsonNode root) {
        JsonNode direct = firstChild(root, "tool_calls", "toolCalls");
        if (direct != null) {
            return direct;
        }
        JsonNode message = child(root, "message");
        JsonNode messageToolCalls = firstChild(message, "tool_calls", "toolCalls");
        if (messageToolCalls != null) {
            return messageToolCalls;
        }
        JsonNode choices = child(root, "choices");
        if (choices != null && choices.isArray() && choices.size() > 0) {
            JsonNode firstChoice = choices.get(0);
            JsonNode choiceMessageToolCalls = firstChild(child(firstChoice, "message"), "tool_calls", "toolCalls");
            if (choiceMessageToolCalls != null) {
                return choiceMessageToolCalls;
            }
        }
        return null;
    }

    private boolean looksLikeProviderToolCall(JsonNode node) {
        if (node == null || !node.isObject()) {
            return false;
        }
        String type = textField(node, "type");
        return "function_call".equalsIgnoreCase(type)
                || child(node, "function") != null
                || child(node, "functionCall") != null
                || (hasText(textField(node, "call_id")) && hasText(textField(node, "name")))
                || (hasText(textField(node, "id")) && hasText(textField(node, "name"))
                && (firstChild(node, "arguments", "input") != null));
    }

    private Map<String, Object> providerToolArguments(
            JsonNode toolCall,
            String providerToolCallId,
            String providerToolName
    ) {
        JsonNode argumentsNode = firstChild(
                child(toolCall, "function"),
                "arguments",
                "args"
        );
        if (argumentsNode == null) {
            argumentsNode = firstChild(child(toolCall, "functionCall"), "args", "arguments");
        }
        if (argumentsNode == null) {
            argumentsNode = firstChild(toolCall, "arguments", "input", "args");
        }
        return AgentRuntimeProviderToolArguments.from(objectMapper, argumentsNode, providerToolCallId, providerToolName);
    }

    private Map<String, Object> providerToolRepairDetails(
            String repairCode,
            String providerToolCallId,
            String providerToolName
    ) {
        return AgentRuntimeProviderToolRepairDetails
                .providerToolMetadata(repairCode, providerToolCallId, providerToolName, allowedDecisionTypes())
                .toMap();
    }

    private AgentRuntimeDecisionType decisionType(String rawType) {
        String normalized = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        try {
            return AgentRuntimeDecisionType.valueOf(normalized);
        } catch (IllegalArgumentException error) {
            String safelyRepaired = normalized.replace('-', '_').replace(' ', '_');
            if (!safelyRepaired.equals(normalized)) {
                try {
                    return AgentRuntimeDecisionType.valueOf(safelyRepaired);
                } catch (IllegalArgumentException ignored) {
                    // Переход к детерминированному восстановлению с исходным значением.
                }
            }
            throw repair(
                    "Планировщик вернул неизвестный тип решения: " + rawType,
                    AgentRuntimeProviderToolRepairDetails
                            .unknownDecisionType(rawType, allowedDecisionTypes())
                            .toMap()
            );
        }
    }

    private List<String> allowedDecisionTypes() {
        return java.util.Arrays.stream(AgentRuntimeDecisionType.values())
                .map(Enum::name)
                .toList();
    }

    private JsonNode child(JsonNode node, String fieldName) {
        if (node == null || fieldName == null) {
            return null;
        }
        JsonNode child = node.get(fieldName);
        return child == null || child.isMissingNode() ? null : child;
    }

    private JsonNode firstChild(JsonNode node, String... fieldNames) {
        if (node == null || fieldNames == null) {
            return null;
        }
        for (String fieldName : fieldNames) {
            JsonNode child = child(node, fieldName);
            if (child != null) {
                return child;
            }
        }
        return null;
    }

    private String textField(JsonNode node, String fieldName) {
        JsonNode child = child(node, fieldName);
        if (child == null || child.isNull()) {
            return null;
        }
        if (child.isValueNode()) {
            return normalized(child.asText());
        }
        return null;
    }

    private String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private AgentRuntimePlannerRepairException repair(String summary, Map<String, Object> details) {
        return new AgentRuntimePlannerRepairException(summary, details);
    }
}
