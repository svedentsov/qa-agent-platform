package com.example.ragollama.tms.agent;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.support.AgentResultBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Базовый абстрактный класс для AI-агентов с LLM интеграцией.
 * <p>
 * Расширяет TestCaseAgent, добавляя:
 * - Интеграцию с UnifiedLlmClient для вызовов LLM
 * - Утилиты для работы с JSON
 * - Построитель результатов AgentResultBuilder
 * <p>
 * Используется как:
 * - TestCaseAgent (базовый) → AbstractLlmAgent → SkillBasedAgent → UnifiedTmsAgent
 */
@Slf4j
public abstract class AbstractLlmAgent extends TestCaseAgent {

    protected final UnifiedLlmClient llmClient;
    protected final ObjectMapper objectMapper;
    protected final JsonExtractorUtil jsonExtractorUtil;

    /**
     * Конструктор с LLM клиентом и утилитами.
     */
    public AbstractLlmAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        super(eventService);
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    // ==================== Result Builder ====================

    /**
     * Создаёт построитель результатов.
     */
    protected AgentResultBuilder resultBuilder() {
        return AgentResultBuilder.create(getAgentName());
    }

    /**
     * Создаёт построитель результатов для тест-кейса.
     */
    protected AgentResultBuilder resultBuilder(UUID testCaseId) {
        return AgentResultBuilder.create(getAgentName()).testCaseId(testCaseId);
    }

    /**
     * Создаёт построитель результатов для проекта.
     */
    protected AgentResultBuilder resultBuilderForProject(UUID projectId) {
        return AgentResultBuilder.create(getAgentName()).projectId(projectId);
    }

    // ==================== LLM Helpers ====================

    /**
     * Выполняет синхронный вызов LLM и возвращает результат.
     */
    protected Mono<String> callLlm(String prompt) {
        log.debug("Calling LLM with prompt length: {}", prompt.length());
        return llmClient.call(prompt)
                .doOnNext(response -> log.debug("LLM response length: {}", response != null ? response.length() : 0))
                .doOnError(e -> log.error("LLM call failed: {}", e.getMessage()));
    }

    /**
     * Выполняет вызов LLM с системным промптом.
     */
    protected Mono<String> callLlm(String systemPrompt, String userPrompt) {
        String fullPrompt = systemPrompt + "\n\n" + userPrompt;
        return callLlm(fullPrompt);
    }

    /**
     * Извлекает JSON из ответа LLM.
     */
    protected String extractJson(String response) {
        if (response == null) {
            return null;
        }
        return jsonExtractorUtil.extractJsonBlock(response);
    }

    /**
     * Парсит JSON в объект.
     */
    protected <T> T parseJson(String json, Class<T> clazz) {
        try {
            return objectMapper.readValue(json, clazz);
        } catch (Exception e) {
            log.error("Failed to parse JSON to {}: {}", clazz.getSimpleName(), e.getMessage());
            return null;
        }
    }

    /**
     * Парсит JSON в Map.
     * Делегирует в JsonExtractorUtil для унификации логики.
     */
    protected Map<String, Object> parseJsonToMap(String json) {
        return jsonExtractorUtil.parseToMap(json);
    }

    /**
     * Парсит JSON в список Map.
     * Делегирует в JsonExtractorUtil для унификации логики.
     */
    protected List<Map<String, Object>> parseJsonToList(String json) {
        return jsonExtractorUtil.parseToList(json);
    }
}
