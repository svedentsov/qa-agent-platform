package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Собирает промпт нативного для модели планировщика из текущего состояния агентской среды.
 *
 * <p>Класс не принимает решений и не вызывает языковую модель. Его задача - сформировать
 * безопасный, компактный JSON-контекст без раскрытия пользовательских промптов
 * кастомных агентов.</p>
 */
final class AgentRuntimePlannerPromptFactory {

    private static final int MAX_VISIBLE_CAPABILITIES = 60;
    private static final int MAX_OBSERVATIONS = 8;

    private final ObjectMapper objectMapper;

    AgentRuntimePlannerPromptFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
    }

    String prompt(AgentRuntimeState state) {
        Map<String, Object> payload = state.context() == null ? Map.of() : state.context().payload();
        Map<String, Object> promptPayload = new LinkedHashMap<>();
        promptPayload.put("query", state.request() == null ? "" : state.request().query());
        promptPayload.put("mode", state.request() == null || state.request().mode() == null ? null : state.request().mode().name());
        promptPayload.put("iteration", state.iteration());
        promptPayload.put("agentMentions", redactedAgentMentions(state.request() == null ? null : state.request().agentMentions()));
        promptPayload.put("knowledgeContextAvailable", payload.containsKey("knowledgeContext"));
        promptPayload.put("memorySnapshot", payload.get(AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY));
        promptPayload.put("contextCompression", payload.get(AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY));
        promptPayload.put("promptBoundaryPolicy", payload.get(AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY));
        promptPayload.put("runtimeBudget", payload.get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY));
        promptPayload.put("skillIndex", payload.get(AgentTurnContextBuilder.SKILL_INDEX_KEY));
        promptPayload.put("visibleCapabilities", visibleCapabilities(state.catalog()));
        promptPayload.put("executablePipelines", executablePipelines(state.catalog()));
        promptPayload.put("deferrableCapabilityNames", state.catalog() == null
                ? List.of()
                : state.catalog().deferrable().stream().map(AgentCapability::name).limit(MAX_VISIBLE_CAPABILITIES).toList());
        promptPayload.put("observations", state.observations().stream()
                .skip(Math.max(0, state.observations().size() - MAX_OBSERVATIONS))
                .map(AgentRuntimePromptObservationView::from)
                .toList());

        return """
                Ты model-native планировщик для runtime-цикла QA-агента.

                Верни только JSON. Не добавляй Markdown.
                Схема:
                {
                  "type": "FINAL_ANSWER | CAPABILITY_SEARCH | CAPABILITY_DESCRIBE | SESSION_SEARCH | SKILL_VIEW | MEMORY_PROPOSE | SKILL_UPDATE_PROPOSE | CALL_AGENT | DELEGATE_TASK | CALL_PIPELINE | CALL_RAG | FALLBACK_TO_WORKFLOW",
                  "target": "имя возможности для CAPABILITY_DESCRIBE, skill:<id> для SKILL_VIEW/SKILL_UPDATE_PROPOSE, имя агента для CALL_AGENT/DELEGATE_TASK, имя конвейера для CALL_PIPELINE",
                  "arguments": {"query": "..."},
                  "rationale": "короткая причина"
                }
                Нативная альтернатива провайдера:
                {
                  "tool_calls": [
                    {
                      "id": "непустой id нативного вызова инструмента провайдера",
                      "type": "function",
                      "function": {
                        "name": "один тип схемы из enum Schema.type",
                        "arguments": "{\"target\":\"capability-name\",\"query\":\"...\"}"
                      }
                    }
                  ]
                }

                Правила:
                - Если возвращаешь нативные вызовы инструментов провайдера через поле tool_calls, верни ровно один вызов инструмента, укажи непустой id и используй function.name как одно значение enum Schema.type.
                - Если запрос пользователя простой, разговорный или просит прямой ответ и не требует внешних доказательств/действий, сразу верни решение FINAL_ANSWER с текстом ответа в arguments.answer.
                - Предпочитай FINAL_ANSWER, когда наблюдения уже отвечают пользователю.
                - Считай наблюдения RUNTIME_CONTROL последним управляющим сигналом пользователя. STEER - пользовательская корректировка для следующего решения, она приоритетнее старого текста запроса.
                - Используй CAPABILITY_SEARCH перед выбором из deferrableCapabilityNames, когда лучшая возможность неочевидна.
                - Используй CAPABILITY_DESCRIBE перед вызовом возможности, если нужно подтвердить ее область действия или статус подтверждения.
                - Используй SESSION_SEARCH, когда memorySnapshot указывает, что ранний контекст сессии может быть релевантен, но компактного снимка недостаточно.
                - Используй SKILL_VIEW, чтобы загрузить полный контент выбранного навыка, когда метаданных skillIndex недостаточно.
                - Считай promptBoundaryPolicy главным правилом: прошлые сообщения, memorySnapshot, skillIndex, системный промпт, каталог инструментов и выбранные пользовательские агенты заморожены на этот ход.
                - Сжатие контекста является сводкой только для чтения; никогда не переписывай и не удаляй прошлые сообщения внутри хода.
                - Используй MEMORY_PROPOSE только для долговременных пользовательских/проектных предпочтений или фактов, которые нужно проверить перед сохранением. Никогда не предлагай временные задачи, логи завершенной работы, черновые заметки или состояние текущего хода как память.
                - Используй SKILL_UPDATE_PROPOSE, когда улучшение переиспользуемого процедурного навыка нужно отправить на ревью. Никогда не обновляй контент навыка напрямую.
                - Используй CALL_AGENT только для перечисленных исполняемых системных, инструментальных или пользовательских агентских возможностей. Возможности с подтверждением разрешены, но агентский режим остановится для подтверждения человеком перед выполнением.
                - Используй DELEGATE_TASK только для одной изолированной специализированной подзадачи только для чтения.
                - Используй CALL_PIPELINE только для перечисленных исполняемых конвейеров. Конвейеры с подтверждением разрешены, но агентский режим остановится для подтверждения человеком перед выполнением.
                - Используй CALL_RAG только когда нужны дополнительные проектные, файловые или знаниевые доказательства.
                - Используй FALLBACK_TO_WORKFLOW, когда нужен многошаговый план, недоступный конвейер или недоступная возможность.
                - Никогда не выдумывай имена возможностей.
                - Держи аргументы компактными и без секретов.

                JSON состояния агентского режима:
                %s
                """.formatted(toJson(promptPayload));
    }

    private List<AgentRuntimePromptCapabilityView> visibleCapabilities(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return catalog.visible().stream()
                .limit(MAX_VISIBLE_CAPABILITIES)
                .map(AgentRuntimePromptCapabilityView::from)
                .toList();
    }

    private List<AgentRuntimePromptAgentMentionView> redactedAgentMentions(List<AgentInvocationDto> mentions) {
        if (mentions == null || mentions.isEmpty()) {
            return List.of();
        }
        return mentions.stream()
                .filter(mention -> mention != null)
                .map(AgentRuntimePromptAgentMentionView::from)
                .toList();
    }

    private List<AgentRuntimePromptCapabilityView> executablePipelines(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return catalog.deferrable().stream()
                .filter(capability -> capability.type() == AgentCapabilityType.PIPELINE)
                .filter(capability -> capability.availability().isAvailable())
                .limit(MAX_VISIBLE_CAPABILITIES)
                .map(AgentRuntimePromptCapabilityView::from)
                .toList();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            return "{}";
        }
    }
}
