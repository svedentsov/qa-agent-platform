package com.example.ragollama.tms.application.service.agents.support;

import com.example.ragollama.agent.AgentResult;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Унифицированный построитель результатов агентов.
 * Обеспечивает консистентную структуру возвращаемых данных.
 */
public class AgentResultBuilder {

    private final String agentName;
    private final Map<String, Object> data = new HashMap<>();
    private final Map<String, Object> metrics = new HashMap<>();
    private final List<String> warnings = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    private boolean approvalRequired = false;
    private String approvalMessage;
    private String message;
    private long startTimeMs;

    private AgentResultBuilder(String agentName) {
        this.agentName = agentName;
        this.startTimeMs = System.currentTimeMillis();
    }

    // ==================== Factory Methods ====================

    /**
     * Создаёт новый построитель для указанного агента.
     *
     * @param agentName имя агента
     * @return построитель
     */
    public static AgentResultBuilder create(String agentName) {
        return new AgentResultBuilder(agentName);
    }

    // ==================== Data Methods ====================

    /**
     * Добавляет данные в результат.
     *
     * @param key   ключ
     * @param value значение
     * @return this
     */
    public AgentResultBuilder data(String key, Object value) {
        this.data.put(key, value);
        return this;
    }

    /**
     * Добавляет все данные из карты.
     *
     * @param data карта данных
     * @return this
     */
    public AgentResultBuilder dataAll(Map<String, Object> data) {
        this.data.putAll(data);
        return this;
    }

    /**
     * Добавляет ID тест-кейса.
     *
     * @param testCaseId ID тест-кейса
     * @return this
     */
    public AgentResultBuilder testCaseId(Object testCaseId) {
        this.data.put("testCaseId", testCaseId);
        return this;
    }

    /**
     * Добавляет ID проекта.
     *
     * @param projectId ID проекта
     * @return this
     */
    public AgentResultBuilder projectId(Object projectId) {
        this.data.put("projectId", projectId);
        return this;
    }

    /**
     * Добавляет название тест-кейса.
     *
     * @param title название
     * @return this
     */
    public AgentResultBuilder testCaseTitle(String title) {
        this.data.put("testCaseTitle", title);
        return this;
    }

    /**
     * Добавляет временную метку анализа.
     *
     * @return this
     */
    public AgentResultBuilder analyzedAt() {
        this.data.put("analyzedAt", OffsetDateTime.now().toString());
        return this;
    }

    // ==================== Metrics Methods ====================

    /**
     * Добавляет метрику.
     *
     * @param key   ключ метрики
     * @param value значение
     * @return this
     */
    public AgentResultBuilder metric(String key, Object value) {
        this.metrics.put(key, value);
        return this;
    }

    /**
     * Добавляет все метрики из карты.
     *
     * @param metrics карта метрик
     * @return this
     */
    public AgentResultBuilder metricsAll(Map<String, Object> metrics) {
        this.metrics.putAll(metrics);
        return this;
    }

    /**
     * Добавляет метрику времени выполнения.
     *
     * @return this
     */
    public AgentResultBuilder executionTime() {
        this.metrics.put("executionTimeMs", System.currentTimeMillis() - startTimeMs);
        return this;
    }

    /**
     * Добавляет метрику количества.
     *
     * @param name  название
     * @param count количество
     * @return this
     */
    public AgentResultBuilder count(String name, int count) {
        this.metrics.put(name + "Count", count);
        return this;
    }

    // ==================== Warnings & Errors ====================

    /**
     * Добавляет предупреждение.
     *
     * @param warning текст предупреждения
     * @return this
     */
    public AgentResultBuilder warning(String warning) {
        this.warnings.add(warning);
        return this;
    }

    /**
     * Добавляет несколько предупреждений.
     *
     * @param warnings список предупреждений
     * @return this
     */
    public AgentResultBuilder warnings(List<String> warnings) {
        this.warnings.addAll(warnings);
        return this;
    }

    /**
     * Добавляет ошибку.
     *
     * @param error текст ошибки
     * @return this
     */
    public AgentResultBuilder error(String error) {
        this.errors.add(error);
        return this;
    }

    // ==================== Message ====================

    /**
     * Добавляет сообщение к результату.
     *
     * @param message сообщение
     * @return this
     */
    public AgentResultBuilder message(String message) {
        this.message = message;
        return this;
    }

    // ==================== Approval ====================

    /**
     * Указывает, что результат требует утверждения.
     *
     * @param message сообщение для утверждения
     * @return this
     */
    public AgentResultBuilder requiresApproval(String message) {
        this.approvalRequired = true;
        this.approvalMessage = message;
        return this;
    }

    // ==================== Build Methods ====================

    /**
     * Строит успешный результат.
     *
     * @return AgentResult
     */
    public AgentResult build() {
        Map<String, Object> output = new HashMap<>();
        output.put("data", data);

        if (!metrics.isEmpty()) {
            output.put("metrics", metrics);
        }

        if (!warnings.isEmpty()) {
            output.put("warnings", warnings);
        }

        if (!errors.isEmpty()) {
            output.put("errors", errors);
        }

        if (approvalRequired) {
            output.put("approvalRequired", true);
            output.put("approvalMessage", approvalMessage);
            return AgentResult.pending(agentName, output);
        }

        return AgentResult.success(agentName, output);
    }

    /**
     * Строит успешный результат с автоматическим добавлением времени выполнения.
     *
     * @return AgentResult
     */
    public AgentResult buildWithTiming() {
        executionTime();
        return build();
    }

    /**
     * Строит результат с ошибкой.
     *
     * @param errorMessage сообщение об ошибке
     * @return AgentResult
     */
    public AgentResult buildFailure(String errorMessage) {
        return AgentResult.failure(agentName, errorMessage);
    }

    /**
     * Строит результат с ошибкой парсинга.
     *
     * @param rawResponse сырой ответ
     * @param error       ошибка
     * @return AgentResult
     */
    public AgentResult buildParseFailure(String rawResponse, String error) {
        Map<String, Object> output = new HashMap<>();
        output.put("parseError", error);
        output.put("rawResponse", rawResponse);
        return AgentResult.failure(agentName, "Failed to parse LLM response: " + error);
    }

    // ==================== Static Helper Methods ====================

    /**
     * Создаёт успешный результат с данными.
     *
     * @param agentName имя агента
     * @param data      данные
     * @return AgentResult
     */
    public static AgentResult success(String agentName, Map<String, Object> data) {
        return create(agentName)
                .dataAll(data)
                .build();
    }

    /**
     * Создаёт успешный результат с данными и метриками.
     *
     * @param agentName имя агента
     * @param data      данные
     * @param metrics   метрики
     * @return AgentResult
     */
    public static AgentResult success(String agentName, Map<String, Object> data, Map<String, Object> metrics) {
        return create(agentName)
                .dataAll(data)
                .metricsAll(metrics)
                .build();
    }

    /**
     * Создаёт результат с предупреждениями.
     *
     * @param agentName имя агента
     * @param data      данные
     * @param warnings  предупреждения
     * @return AgentResult
     */
    public static AgentResult successWithWarnings(String agentName, Map<String, Object> data, String... warnings) {
        return create(agentName)
                .dataAll(data)
                .warnings(List.of(warnings))
                .build();
    }

    /**
     * Создаёт результат, требующий утверждения.
     *
     * @param agentName       имя агента
     * @param data            данные
     * @param approvalMessage сообщение для утверждения
     * @return AgentResult
     */
    public static AgentResult pendingApproval(String agentName, Map<String, Object> data, String approvalMessage) {
        return create(agentName)
                .dataAll(data)
                .requiresApproval(approvalMessage)
                .build();
    }

    /**
     * Создаёт результат ошибки.
     *
     * @param agentName    имя агента
     * @param errorMessage сообщение об ошибке
     * @return AgentResult
     */
    public static AgentResult failure(String agentName, String errorMessage) {
        return AgentResult.failure(agentName, errorMessage);
    }
}