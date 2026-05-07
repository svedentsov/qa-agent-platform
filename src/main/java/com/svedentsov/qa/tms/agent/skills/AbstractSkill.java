package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Базовый абстрактный класс для Skills с общим функционалом.
 * <p>
 * Предоставляет:
 * - JSON parsing через JsonExtractorUtil
 * - Error handling и logging
 * - Вспомогательные методы для работы с LLM
 * - Circuit Breaker для отказоустойчивости LLM вызовов
 * - Утилиты для построения промптов
 *
 * @param <TContext> тип контекста выполнения
 */
@Slf4j
public abstract class AbstractSkill<TContext> implements AgentSkill<TContext> {

    protected final UnifiedLlmClient llmClient;
    protected final ObjectMapper objectMapper;
    protected final JsonExtractorUtil jsonExtractorUtil;

    // Circuit Breaker для LLM вызовов
    private final CircuitBreaker llmCircuitBreaker;

    // Кэш Circuit Breaker'ов по имени skill
    private static final Map<String, CircuitBreaker> circuitBreakerCache = new ConcurrentHashMap<>();

    protected AbstractSkill(UnifiedLlmClient llmClient, ObjectMapper objectMapper, JsonExtractorUtil jsonExtractorUtil) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.llmCircuitBreaker = getOrCreateCircuitBreaker();
    }

    /**
     * Создаёт или возвращает существующий Circuit Breaker для skill.
     */
    private CircuitBreaker getOrCreateCircuitBreaker() {
        String skillName = getName();
        return circuitBreakerCache.computeIfAbsent(skillName, name -> {
            CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                    .slidingWindowSize(10)
                    .failureRateThreshold(50.0f)
                    .waitDurationInOpenState(Duration.ofSeconds(30))
                    .permittedNumberOfCallsInHalfOpenState(3)
                    .slowCallDurationThreshold(Duration.ofSeconds(60))
                    .slowCallRateThreshold(80.0f)
                    .recordExceptions(Exception.class)
                    .build();

            CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(config);
            CircuitBreaker cb = registry.circuitBreaker("llm-skill-" + name, config);

            cb.getEventPublisher()
                    .onStateTransition(event -> log.warn("Circuit Breaker '{}': состояние изменено {} -> {}",
                            name, event.getStateTransition().getFromState(), event.getStateTransition().getToState()))
                    .onError(event -> log.warn("Circuit Breaker '{}': зафиксирована ошибка {}",
                            name, event.getThrowable().getMessage()))
                    .onSuccess(event -> log.debug("Circuit Breaker '{}': успешный вызов за {} мс",
                            name, event.getElapsedDuration().toMillis()));
            return cb;
        });
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    // ==================== LLM Operations ====================

    /**
     * Выполняет вызов LLM через Circuit Breaker для отказоустойчивости.
     */
    protected Mono<String> callLlmWithCircuitBreaker(String prompt) {
        log.debug("Вызов LLM через Circuit Breaker для skill: {}", getName());

        return Mono.just(prompt)
                .transformDeferred(CircuitBreakerOperator.of(llmCircuitBreaker))
                .flatMap(p -> llmClient.call(p))
                .onErrorMap(e -> {
                    if (e instanceof io.github.resilience4j.circuitbreaker.CallNotPermittedException) {
                        log.error("Circuit Breaker ОТКРЫТ для skill {}, вызов отклонён", getName());
                        return new SkillExecutionException(
                                "Circuit Breaker открыт — сервис LLM недоступен", e);
                    }
                    return new SkillExecutionException("Ошибка вызова LLM: " + e.getMessage(), e);
                });
    }

    /**
     * Выполняет вызов LLM через Circuit Breaker с fallback значением.
     */
    protected Mono<String> callLlmWithCircuitBreakerAndFallback(String prompt, String fallback) {
        return callLlmWithCircuitBreaker(prompt)
                .onErrorResume(e -> {
                    log.warn("Ошибка вызова LLM через Circuit Breaker для skill {}, используется fallback: {}", getName(), e.getMessage());
                    return Mono.just(fallback);
                });
    }

    /**
     * Возвращает текущее состояние Circuit Breaker.
     */
    protected CircuitBreaker.State getCircuitBreakerState() {
        return llmCircuitBreaker.getState();
    }

    /**
     * Проверяет, открыт ли Circuit Breaker.
     */
    protected boolean isCircuitBreakerOpen() {
        return llmCircuitBreaker.getState() == CircuitBreaker.State.OPEN;
    }

    /**
     * Возвращает метрики Circuit Breaker.
     */
    protected CircuitBreaker.Metrics getCircuitBreakerMetrics() {
        return llmCircuitBreaker.getMetrics();
    }

    // ==================== Circuit Breaker Wrappers for LLM Client ====================

    /**
     * Выполняет вызов LLM для JSON через Circuit Breaker.
     */
    protected Mono<String> callLlmForJsonWithCircuitBreaker(String prompt) {
        return Mono.just(prompt)
                .transformDeferred(CircuitBreakerOperator.of(llmCircuitBreaker))
                .flatMap(p -> llmClient.callForJson(p, ModelCapability.BALANCED))
                .onErrorMap(e -> {
                    if (e instanceof io.github.resilience4j.circuitbreaker.CallNotPermittedException) {
                        log.error("Circuit Breaker ОТКРЫТ для skill {}, JSON-вызов отклонён", getName());
                        return new SkillExecutionException("Circuit Breaker открыт — сервис LLM недоступен", e);
                    }
                    return new SkillExecutionException("Ошибка JSON-вызова LLM: " + e.getMessage(), e);
                });
    }

    /**
     * Выполняет вызов LLM с шаблоном для JSON через Circuit Breaker.
     */
    protected Mono<String> callLlmWithTemplateForJsonWithCircuitBreaker(String templateName, Map<String, Object> params) {
        return Mono.just(params)
                .transformDeferred(CircuitBreakerOperator.of(llmCircuitBreaker))
                .flatMap(p -> llmClient.callWithTemplateForJson(templateName, p, ModelCapability.BALANCED))
                .onErrorMap(e -> {
                    if (e instanceof io.github.resilience4j.circuitbreaker.CallNotPermittedException) {
                        log.error("Circuit Breaker ОТКРЫТ для skill {}, вызов шаблона отклонён", getName());
                        return new SkillExecutionException("Circuit Breaker открыт — сервис LLM недоступен", e);
                    }
                    return new SkillExecutionException("Ошибка вызова шаблона LLM: " + e.getMessage(), e);
                });
    }

    /**
     * Выполняет вызов LLM с шаблоном для JSON с токенами через Circuit Breaker.
     */
    protected Mono<UnifiedLlmClient.TokenUsageResponse> callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(
            String templateName, Map<String, Object> params) {
        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(templateName, params, null);
    }

    protected Mono<UnifiedLlmClient.TokenUsageResponse> callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(
            String templateName, Map<String, Object> params, Integer maxOutputTokens) {
        return Mono.just(params)
                .transformDeferred(CircuitBreakerOperator.of(llmCircuitBreaker))
                .flatMap(p -> llmClient.callWithTemplateForJsonWithTokenUsage(
                        templateName, p, ModelCapability.BALANCED, maxOutputTokens))
                .onErrorMap(e -> {
                    if (e instanceof io.github.resilience4j.circuitbreaker.CallNotPermittedException) {
                        log.error("Circuit Breaker ОТКРЫТ для skill {}, вызов с токенами отклонён", getName());
                        return new SkillExecutionException("Circuit Breaker открыт — сервис LLM недоступен", e);
                    }
                    return new SkillExecutionException("Ошибка вызова LLM с токенами: " + e.getMessage(), e);
                });
    }

    /**
     * Выполняет вызов LLM с шаблоном для токенов через Circuit Breaker.
     */
    protected Mono<UnifiedLlmClient.TokenUsageResponse> callLlmWithTemplateForTokenUsageCircuitBreaker(
            String templateName, Map<String, Object> params) {
        return Mono.just(params)
                .transformDeferred(CircuitBreakerOperator.of(llmCircuitBreaker))
                .flatMap(p -> llmClient.callWithTemplateForTokenUsage(templateName, p, ModelCapability.BALANCED))
                .onErrorMap(e -> {
                    if (e instanceof io.github.resilience4j.circuitbreaker.CallNotPermittedException) {
                        log.error("Circuit Breaker ОТКРЫТ для skill {}, вызов токенов шаблона отклонён", getName());
                        return new SkillExecutionException("Circuit Breaker открыт — сервис LLM недоступен", e);
                    }
                    return new SkillExecutionException("Ошибка вызова токенов шаблона LLM: " + e.getMessage(), e);
                });
    }

    // ==================== JSON Parsing ====================

    /**
     * Извлекает JSON блок из ответа LLM.
     */
    protected String extractJson(String response) {
        String extracted = jsonExtractorUtil.extractJsonBlock(response);
        return extracted.isEmpty() ? "{}" : extracted;
    }

    /**
     * Парсит JSON в Map.
     */
    protected Map<String, Object> parseJsonToMap(String json) {
        try {
            return jsonExtractorUtil.parseToMap(json);
        } catch (Exception e) {
            log.warn("Ошибка парсинга JSON для skill {}: {}", getName(), e.getMessage());
            return new HashMap<>();
        }
    }

    /**
     * Парсит JSON в список Map.
     */
    protected List<Map<String, Object>> parseJsonToList(String json) {
        try {
            return jsonExtractorUtil.parseToList(json);
        } catch (Exception e) {
            log.warn("Ошибка парсинга JSON-списка для skill {}: {}", getName(), e.getMessage());
            return List.of();
        }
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
    protected Mono<AgentSkillResult> error(String message) {
        log.warn("Ошибка skill {}: {}", getName(), message);
        return Mono.just(AgentSkillResult.failure(getName(), message));
    }

    /**
     * Создаёт ошибку выполнения Skill с исключением.
     */
    protected Mono<AgentSkillResult> error(String message, Throwable cause) {
        log.warn("Ошибка skill {}: {}", getName(), message, cause);
        return Mono.just(AgentSkillResult.failure(getName(), message + ": " + cause.getMessage()));
    }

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
