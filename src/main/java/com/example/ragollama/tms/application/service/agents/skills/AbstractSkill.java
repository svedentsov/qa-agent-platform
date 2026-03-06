package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Базовый абстрактный класс для Skills с общим функционалом.
 * <p>
 * Предоставляет:
 * - JSON parsing через JsonExtractorUtil
 * - Error handling и logging
 * - Вспомогательные методы для работы с LLM
 * - Утилиты для построения промптов
 *
 * @param <TContext> тип контекста выполнения
 * @param <TResult>  тип результата
 */
@Slf4j
public abstract class AbstractSkill<TContext, TResult> implements AgentSkill<TContext, TResult> {

    protected final UnifiedLlmClient llmClient;
    protected final ObjectMapper objectMapper;
    protected final JsonExtractorUtil jsonExtractorUtil;

    protected AbstractSkill(UnifiedLlmClient llmClient, ObjectMapper objectMapper, JsonExtractorUtil jsonExtractorUtil) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    // ==================== LLM Operations ====================

    /**
     * Выполняет вызов LLM с обработкой ошибок.
     */
    protected Mono<String> callLlm(String prompt) {
        return llmClient.call(prompt)
                .onErrorMap(e -> new SkillExecutionException("LLM call failed: " + e.getMessage(), e));
    }

    /**
     * Выполняет вызов LLM с fallback значением.
     */
    protected Mono<String> callLlmWithFallback(String prompt, String fallback) {
        return callLlm(prompt)
                .onErrorResume(e -> {
                    log.warn("LLM call failed for skill {}, using fallback: {}", getName(), e.getMessage());
                    return Mono.just(fallback);
                });
    }

    // ==================== JSON Parsing ====================

    /**
     * Извлекает JSON блок из ответа LLM.
     */
    protected String extractJson(String response) {
        if (response == null || response.isEmpty()) {
            return "{}";
        }
        
        // Пытаемся найти JSON в markdown блоке
        if (response.contains("```json")) {
            int start = response.indexOf("```json") + 7;
            int end = response.indexOf("```", start);
            if (end > start) {
                return response.substring(start, end).trim();
            }
        }
        
        // Пытаемся найти JSON в обычном блоке кода
        if (response.contains("```")) {
            int start = response.indexOf("```") + 3;
            // Пропускаем возможный идентификатор языка
            while (start < response.length() && response.charAt(start) != '\n' && response.charAt(start) != '{') {
                start++;
            }
            if (start < response.length() && response.charAt(start) == '\n') {
                start++;
            }
            int end = response.indexOf("```", start);
            if (end > start) {
                return response.substring(start, end).trim();
            }
        }
        
        // Пытаемся найти JSON объект напрямую
        int start = response.indexOf('{');
        int end = response.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return response.substring(start, end + 1);
        }
        
        return response;
    }

    /**
     * Парсит JSON в Map.
     */
    protected Map<String, Object> parseJsonToMap(String json) {
        try {
            String extracted = extractJson(json);
            return jsonExtractorUtil.parseToMap(extracted);
        } catch (Exception e) {
            log.warn("Failed to parse JSON for skill {}: {}", getName(), e.getMessage());
            return new HashMap<>();
        }
    }

    /**
     * Парсит JSON в список Map.
     */
    protected List<Map<String, Object>> parseJsonToList(String json) {
        try {
            String extracted = extractJson(json);
            return jsonExtractorUtil.parseToList(extracted);
        } catch (Exception e) {
            log.warn("Failed to parse JSON list for skill {}: {}", getName(), e.getMessage());
            return List.of();
        }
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

    // ==================== Prompt Building ====================

    /**
     * Строит промпт с JSON-форматом ответа.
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
     * Безопасное преобразование в строку.
     */
    protected String safeStr(Object value) {
        if (value == null) {
            return "Не указано";
        }
        return value.toString();
    }

    /**
     * Форматирует список элементов в строку.
     */
    protected String formatList(List<?> items, String delimiter) {
        if (items == null || items.isEmpty()) {
            return "Не указаны";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(delimiter);
            }
            sb.append(safeStr(items.get(i)));
        }
        return sb.toString();
    }

    // ==================== Error Handling ====================

    /**
     * Создаёт ошибку выполнения Skill.
     */
    protected Mono<TResult> error(String message) {
        log.warn("Skill {} error: {}", getName(), message);
        return Mono.just(createErrorResult(message));
    }

    /**
     * Создаёт ошибку выполнения Skill с исключением.
     */
    protected Mono<TResult> error(String message, Throwable cause) {
        log.warn("Skill {} error: {}", getName(), message, cause);
        return Mono.just(createErrorResult(message + ": " + cause.getMessage()));
    }

    /**
     * Создаёт результат с ошибкой. Должен быть переопределён в наследниках.
     */
    protected abstract TResult createErrorResult(String message);

    // ==================== Exception ====================

    /**
     * Исключение при выполнении Skill.
     */
    public static class SkillExecutionException extends RuntimeException {
        public SkillExecutionException(String message, Throwable cause) {
            super(message, cause);
        }

        public SkillExecutionException(String message) {
            super(message);
        }
    }
}