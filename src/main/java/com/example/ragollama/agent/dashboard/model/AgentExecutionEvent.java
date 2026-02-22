package com.example.ragollama.agent.dashboard.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * Событие выполнения агента для real-time мониторинга.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Событие выполнения агента в реальном времени")
public class AgentExecutionEvent {

    @Schema(description = "Уникальный ID события")
    private String eventId;

    @Schema(description = "ID агента")
    private String agentId;

    @Schema(description = "Имя агента")
    private String agentName;

    @Schema(description = "Уровень агента (L2-L6)")
    private String agentLevel;

    @Schema(description = "Статус выполнения")
    private ExecutionStatus status;

    @Schema(description = "Время начала выполнения")
    private Instant startedAt;

    @Schema(description = "Время окончания выполнения")
    private Instant completedAt;

    @Schema(description = "Продолжительность в миллисекундах")
    private Long durationMs;

    @Schema(description = "Количество использованных токенов (input)")
    private Integer inputTokens;

    @Schema(description = "Количество использованных токенов (output)")
    private Integer outputTokens;

    @Schema(description = "Общее количество токенов")
    private Integer totalTokens;

    @Schema(description = "Стоимость в USD")
    private Double costUsd;

    @Schema(description = "Название LLM модели")
    private String modelName;

    @Schema(description = "ID запроса")
    private String requestId;

    @Schema(description = "ID сессии")
    private String sessionId;

    @Schema(description = "Сообщение об ошибке (если есть)")
    private String errorMessage;

    @Schema(description = "Дополнительные метаданные")
    private Map<String, Object> metadata;

    @Schema(description = "Прогресс выполнения (0-100)")
    private Integer progressPercent;

    @Schema(description = "Текущий шаг/этап выполнения")
    private String currentStep;

    /**
     * Статусы выполнения агента
     */
    public enum ExecutionStatus {
        QUEUED,      // В очереди на выполнение
        STARTED,     // Начало выполнения
        RUNNING,     // Выполняется
        COMPLETED,   // Успешно завершен
        FAILED,      // Ошибка выполнения
        CANCELLED,   // Отменен
        TIMEOUT      // Превышен таймаут
    }
}
