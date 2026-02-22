package com.example.ragollama.agent.dashboard.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * DTO для отображения алертов агентов.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Алерты агентов")
public class AlertDto {

    @Schema(description = "ID алерта")
    private String id;

    @Schema(description = "Тип алерта")
    private AlertType alertType;

    @Schema(description = "Уровень серьезности")
    private Severity severity;

    @Schema(description = "ID агента")
    private String agentId;

    @Schema(description = "Имя агента")
    private String agentName;

    @Schema(description = "Заголовок алерта")
    private String title;

    @Schema(description = "Сообщение алерта")
    private String message;

    @Schema(description = "Детали алерта")
    private Map<String, Object> details;

    @Schema(description = "Имя метрики")
    private String metricName;

    @Schema(description = "Значение метрики")
    private Double metricValue;

    @Schema(description = "Пороговое значение")
    private Double thresholdValue;

    @Schema(description = "Статус алерта")
    private AlertStatus status;

    @Schema(description = "Время срабатывания")
    private Instant triggeredAt;

    @Schema(description = "Время подтверждения")
    private Instant acknowledgedAt;

    @Schema(description = "Кем подтвержден")
    private String acknowledgedBy;

    @Schema(description = "Время разрешения")
    private Instant resolvedAt;

    @Schema(description = "Время обновления")
    private Instant updatedAt;

    /**
     * Типы алертов
     */
    public enum AlertType {
        HIGH_LATENCY,           // Высокая задержка
        HIGH_ERROR_RATE,        // Высокий процент ошибок
        HIGH_TOKEN_USAGE,       // Высокое потребление токенов
        BUDGET_EXCEEDED,        // Превышение бюджета
        QUOTA_EXCEEDED,         // Превышение квоты
        ANOMALY_DETECTED,       // Обнаружена аномалия
        AGENT_FAILURE,          // Сбой агента
        AGENT_TIMEOUT,          // Таймаут агента
        EXECUTION_FAILED,       // Ошибка выполнения
        THRESHOLD_BREACH       // Превышение порога
    }

    /**
     * Уровни серьезности
     */
    public enum Severity {
        INFO,       // Информационный
        WARNING,    // Предупреждение
        CRITICAL    // Критический
    }

    /**
     * Статусы алерта
     */
    public enum AlertStatus {
        ACTIVE,         // Активен
        ACKNOWLEDGED,  // Подтвержден
        RESOLVED       // Разрешен
    }

    /**
     * Запрос на создание/обновление алерта
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlertRequest {
        private AlertType alertType;
        private Severity severity;
        private String agentId;
        private String agentName;
        private String title;
        private String message;
        private Map<String, Object> details;
        private String metricName;
        private Double metricValue;
        private Double thresholdValue;
    }

    /**
     * Запрос на создание правила алерта
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlertRuleRequest {
        private String name;
        private String description;
        private String agentId;
        private String metricName;
        private String operator;
        private Double thresholdValue;
        private Integer durationSeconds;
        private Severity severity;
        private String titleTemplate;
        private String messageTemplate;
        private boolean notifyWebsocket;
        private boolean notifyEmail;
        private List<String> emailRecipients;
    }

    /**
     * Правило алерта
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlertRuleDto {
        private String id;
        private String name;
        private String description;
        private String agentId;
        private String metricName;
        private String operator;
        private Double thresholdValue;
        private Integer durationSeconds;
        private Severity severity;
        private String titleTemplate;
        private String messageTemplate;
        private boolean notifyWebsocket;
        private boolean notifyEmail;
        private List<String> emailRecipients;
        private boolean isEnabled;
        private Instant createdAt;
        
        @Schema(description = "Время обновления")
        private Instant updatedAt;
    }

    /**
     * Ответ со списком алертов
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlertListResponse {
        private List<AlertDto> alerts;
        private int totalCount;
        private int activeCount;
        private int criticalCount;
        private int warningCount;
    }
}
