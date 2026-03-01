package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.application.service.agents.support.AgentResultBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Базовый абстрактный класс для AI-агентов, использующих LLM.
 * Расширяет TestCaseAgent, добавляя:
 * - Управление UnifiedLlmClient (унифицированный LLM клиент)
 * - Унифицированный вызов LLM с обработкой ошибок
 * - Парсинг ответов через JsonExtractorUtil
 * - Интеграцию с AgentPromptBuilder и AgentResultBuilder
 * 
 * @see TestCaseAgent
 * @see UnifiedLlmClient
 * @see JsonExtractorUtil
 * @see AgentPromptBuilder
 * @see AgentResultBuilder
 */
@Slf4j
public abstract class AbstractLlmAgent extends TestCaseAgent {

    protected final UnifiedLlmClient llmClient;
    protected final ObjectMapper objectMapper;
    protected final JsonExtractorUtil jsonExtractorUtil;
    protected final AgentPromptBuilder promptBuilder;

    /**
     * Конструктор с UnifiedLlmClient.
     * Рекомендуется использовать этот конструктор для новых агентов.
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
        this.promptBuilder = null;
    }

    /**
     * Конструктор с UnifiedLlmClient и AgentPromptBuilder.
     */
    public AbstractLlmAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService);
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.promptBuilder = promptBuilder;
    }

    // ==================== LLM Execution (UnifiedLlmClient) ====================

    /**
     * Выполняет вызов LLM с заданным промптом через UnifiedLlmClient.
     * Использует модель по умолчанию (BALANCED).
     * 
     * @param prompt промпт для LLM
     * @return ответ LLM как строка
     */
    protected Mono<String> executeLlmCall(String prompt) {
        return llmClient.call(prompt)
                .onErrorMap(e -> new LlmExecutionException("LLM call failed: " + e.getMessage(), e));
    }

    /**
     * Выполняет вызов LLM с указанной capability.
     * 
     * @param prompt     промпт для LLM
     * @param capability требуемая capability модели
     * @return ответ LLM как строка
     */
    protected Mono<String> executeLlmCall(String prompt, ModelCapability capability) {
        return llmClient.call(prompt, capability)
                .onErrorMap(e -> new LlmExecutionException("LLM call failed: " + e.getMessage(), e));
    }

    /**
     * Выполняет вызов LLM с ожиданием JSON ответа.
     * 
     * @param prompt     промпт для LLM
     * @param capability требуемая capability модели
     * @return ответ LLM как строка (JSON)
     */
    protected Mono<String> executeLlmCallForJson(String prompt, ModelCapability capability) {
        return llmClient.callForJson(prompt, capability)
                .onErrorMap(e -> new LlmExecutionException("LLM JSON call failed: " + e.getMessage(), e));
    }

    /**
     * Выполняет вызов LLM с обработкой ошибок и fallback значением.
     * 
     * @param prompt   промпт для LLM
     * @param fallback значение, возвращаемое при ошибке
     * @return ответ LLM или fallback
     */
    protected Mono<String> executeLlmCallWithFallback(String prompt, String fallback) {
        return executeLlmCall(prompt)
                .onErrorResume(e -> {
                    log.warn("LLM call failed, using fallback for agent {}: {}", 
                            getAgentName(), e.getMessage());
                    return Mono.just(fallback);
                });
    }

    /**
     * Выполняет вызов LLM с шаблоном промпта.
     * 
     * @param templateName имя шаблона
     * @param params       параметры для шаблона
     * @return ответ LLM как строка
     */
    protected Mono<String> executeLlmCallWithTemplate(String templateName, Map<String, Object> params) {
        if (llmClient != null) {
            return llmClient.callWithTemplate(templateName, params)
                    .onErrorMap(e -> new LlmExecutionException("LLM template call failed: " + e.getMessage(), e));
        }
        throw new IllegalStateException("UnifiedLlmClient not available for template calls");
    }

    /**
     * Выполняет вызов LLM с шаблоном промпта и указанной capability.
     * 
     * @param templateName имя шаблона
     * @param params       параметры для шаблона
     * @param capability   требуемая capability модели
     * @return ответ LLM как строка
     */
    protected Mono<String> executeLlmCallWithTemplate(
            String templateName, 
            Map<String, Object> params, 
            ModelCapability capability) {
        if (llmClient != null) {
            return llmClient.callWithTemplate(templateName, params, capability)
                    .onErrorMap(e -> new LlmExecutionException("LLM template call failed: " + e.getMessage(), e));
        }
        throw new IllegalStateException("UnifiedLlmClient not available for template calls");
    }

    /**
     * Выполняет быстрый LLM запрос (FASTEST capability).
     * 
     * @param prompt промпт для LLM
     * @return ответ LLM
     */
    protected Mono<String> executeLlmCallFast(String prompt) {
        return executeLlmCall(prompt, ModelCapability.FASTEST);
    }

    /**
     * Выполняет надежный LLM запрос (FAST_RELIABLE capability).
     * 
     * @param prompt промпт для LLM
     * @return ответ LLM
     */
    protected Mono<String> executeLlmCallReliable(String prompt) {
        return executeLlmCall(prompt, ModelCapability.FAST_RELIABLE);
    }

    // ==================== JSON Parsing ====================

    /**
     * Извлекает JSON блок из ответа LLM.
     */
    protected String extractJson(String response) {
        return jsonExtractorUtil.extractJsonBlock(response);
    }

    /**
     * Парсит ответ LLM в Map.
     */
    protected Map<String, Object> parseToMap(String response) {
        return jsonExtractorUtil.parseToMap(response);
    }

    /**
     * Парсит ответ LLM в список Map.
     */
    protected List<Map<String, Object>> parseToList(String response) {
        return jsonExtractorUtil.parseToList(response);
    }

    /**
     * Извлекает строковое значение из JSON.
     */
    protected String extractString(String json, String key, String defaultValue) {
        return jsonExtractorUtil.extractString(json, key, defaultValue);
    }

    /**
     * Извлекает числовое значение из JSON.
     */
    protected double extractDouble(String json, String key, double defaultValue) {
        return jsonExtractorUtil.extractDouble(json, key, defaultValue);
    }

    /**
     * Извлекает целочисленное значение из JSON.
     */
    protected int extractInt(String json, String key, int defaultValue) {
        return jsonExtractorUtil.extractInt(json, key, defaultValue);
    }

    /**
     * Извлекает boolean значение из JSON.
     */
    protected boolean extractBoolean(String json, String key, boolean defaultValue) {
        return jsonExtractorUtil.extractBoolean(json, key, defaultValue);
    }

    /**
     * Извлекает список строк из JSON.
     */
    protected List<String> extractStringList(String json, String key) {
        return jsonExtractorUtil.extractStringList(json, key);
    }

    /**
     * Извлекает вложенный объект из JSON.
     */
    protected Map<String, Object> extractMap(String json, String key) {
        return jsonExtractorUtil.extractMap(json, key);
    }

    // ==================== Prompt Building Helpers ====================

    /**
     * Формирует базовую структуру промпта с JSON-форматом ответа.
     */
    protected String buildPromptWithJsonFormat(String context, String task, String jsonFormat) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(context).append("\n\n");
        prompt.append("## Задача\n");
        prompt.append(task).append("\n\n");
        prompt.append("Ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append(jsonFormat);
        prompt.append("\n```\n\n");
        prompt.append("Верни только JSON без дополнительного текста.");
        return prompt.toString();
    }

    /**
     * Формирует промпт для анализа тест-кейса.
     */
    protected String buildTestCaseAnalysisPrompt(
            String testCaseTitle,
            String testCaseDescription,
            String analysisTask,
            String jsonFormat) {
        
        StringBuilder context = new StringBuilder();
        context.append("## Тест-кейс\n");
        context.append("**Название:** ").append(safeStr(testCaseTitle)).append("\n");
        context.append("**Описание:** ").append(safeStr(testCaseDescription)).append("\n");
        
        return buildPromptWithJsonFormat(context.toString(), analysisTask, jsonFormat);
    }

    protected String safeStr(Object value) {
        return value != null ? value.toString() : "Не указано";
    }

    // ==================== High-Level Analysis Methods ====================

    /**
     * Выполняет анализ тест-кейса через LLM с использованием AgentPromptBuilder.
     *
     * @param testCase       тест-кейс для анализа
     * @param taskDescription описание задачи
     * @param jsonFormat      ожидаемый JSON формат
     * @return результат анализа как Map
     */
    protected Mono<Map<String, Object>> analyzeTestCase(
            TestCase testCase,
            String taskDescription,
            String jsonFormat) {
        
        if (promptBuilder != null) {
            String prompt = promptBuilder.buildTestCaseAnalysisPrompt(
                    testCase, taskDescription, jsonFormat);
            return executeLlmCall(prompt)
                    .map(this::parseToMap)
                    .onErrorResume(e -> {
                        log.warn("TestCase analysis failed for agent {}: {}", getAgentName(), e.getMessage());
                        return Mono.just(Map.of("error", e.getMessage()));
                    });
        }
        
        // Fallback на старый метод
        String prompt = buildTestCaseAnalysisPrompt(
                testCase.getTitle(),
                testCase.getDescription(),
                taskDescription,
                jsonFormat);
        
        return executeLlmCall(prompt)
                .map(this::parseToMap)
                .onErrorResume(e -> {
                    log.warn("TestCase analysis failed for agent {}: {}", getAgentName(), e.getMessage());
                    return Mono.just(Map.of("error", e.getMessage()));
                });
    }

    /**
     * Выполняет анализ списка тест-кейсов.
     *
     * @param testCasesSummary сводка тест-кейсов
     * @param taskDescription  описание задачи
     * @param jsonFormat       ожидаемый JSON формат
     * @return результат анализа как Map
     */
    protected Mono<Map<String, Object>> analyzeTestCases(
            String testCasesSummary,
            String taskDescription,
            String jsonFormat) {
        
        if (promptBuilder != null) {
            String prompt = promptBuilder.buildTestCasesListPrompt(
                    testCasesSummary, taskDescription, jsonFormat);
            return executeLlmCall(prompt)
                    .map(this::parseToMap)
                    .onErrorResume(e -> {
                        log.warn("TestCases analysis failed for agent {}: {}", getAgentName(), e.getMessage());
                        return Mono.just(Map.of("error", e.getMessage()));
                    });
        }
        
        String prompt = buildPromptWithJsonFormat(
                "## Тест-кейсы:\n" + testCasesSummary,
                taskDescription,
                jsonFormat);
        
        return executeLlmCall(prompt)
                .map(this::parseToMap)
                .onErrorResume(e -> {
                    log.warn("TestCases analysis failed for agent {}: {}", getAgentName(), e.getMessage());
                    return Mono.just(Map.of("error", e.getMessage()));
                });
    }

    /**
     * Выполняет анализ проекта.
     *
     * @param projectName      название проекта
     * @param statistics       статистика проекта
     * @param testCasesSummary сводка тест-кейсов
     * @param taskDescription  описание задачи
     * @param jsonFormat       ожидаемый JSON формат
     * @return результат анализа как Map
     */
    protected Mono<Map<String, Object>> analyzeProject(
            String projectName,
            Map<String, Object> statistics,
            String testCasesSummary,
            String taskDescription,
            String jsonFormat) {
        
        if (promptBuilder != null) {
            String prompt = promptBuilder.buildProjectAnalysisPrompt(
                    projectName, statistics, testCasesSummary, taskDescription, jsonFormat);
            return executeLlmCall(prompt)
                    .map(this::parseToMap)
                    .onErrorResume(e -> {
                        log.warn("Project analysis failed for agent {}: {}", getAgentName(), e.getMessage());
                        return Mono.just(Map.of("error", e.getMessage()));
                    });
        }
        
        // Fallback
        StringBuilder context = new StringBuilder();
        context.append("## Проект: ").append(projectName).append("\n");
        context.append("## Статистика:\n");
        statistics.forEach((k, v) -> context.append("- ").append(k).append(": ").append(v).append("\n"));
        context.append("\n## Тест-кейсы:\n").append(testCasesSummary);
        
        String prompt = buildPromptWithJsonFormat(context.toString(), taskDescription, jsonFormat);
        return executeLlmCall(prompt)
                .map(this::parseToMap)
                .onErrorResume(e -> {
                    log.warn("Project analysis failed for agent {}: {}", getAgentName(), e.getMessage());
                    return Mono.just(Map.of("error", e.getMessage()));
                });
    }

    // ==================== Result Building ====================

    /**
     * Создаёт результат с данными и метриками времени выполнения.
     */
    protected AgentResult successWithTiming(Map<String, Object> data, long startTimeMs) {
        Map<String, Object> metrics = new java.util.HashMap<>();
        metrics.put("executionTimeMs", System.currentTimeMillis() - startTimeMs);
        return success(data, metrics);
    }

    /**
     * Создаёт результат с ошибкой парсинга.
     */
    protected AgentResult parseFailure(String rawResponse, String error) {
        Map<String, Object> data = new java.util.HashMap<>();
        data.put("parseError", error);
        data.put("rawResponse", rawResponse);
        return AgentResult.failure(getAgentName(), "Failed to parse LLM response: " + error);
    }

    /**
     * Создаёт построитель результатов.
     *
     * @return AgentResultBuilder
     */
    protected AgentResultBuilder resultBuilder() {
        return AgentResultBuilder.create(getAgentName());
    }

    /**
     * Создаёт построитель результатов с ID тест-кейса.
     *
     * @param testCaseId ID тест-кейса
     * @return AgentResultBuilder
     */
    protected AgentResultBuilder resultBuilder(UUID testCaseId) {
        return AgentResultBuilder.create(getAgentName())
                .testCaseId(testCaseId);
    }

    // ==================== Exception ====================

    /**
     * Исключение при выполнении LLM запроса.
     */
    public static class LlmExecutionException extends RuntimeException {
        public LlmExecutionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}