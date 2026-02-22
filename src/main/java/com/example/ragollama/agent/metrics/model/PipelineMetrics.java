package com.example.ragollama.agent.metrics.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * Метрики пайплайна CI/CD.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PipelineMetrics {
    
    /**
     * ID пайплайна.
     */
    private String pipelineId;
    
    /**
     * Название пайплайна.
     */
    private String name;
    
    /**
     * Статус пайплайна.
     */
    private PipelineStatus status;
    
    /**
     * Время запуска.
     */
    private Instant startTime;
    
    /**
     * Время завершения.
     */
    private Instant endTime;
    
    /**
     * Длительность в секундах.
     */
    private long durationSeconds;
    
    /**
     * Инициировавший пользователь.
     */
    private String triggeredBy;
    
    /**
     * Ветка.
     */
    private String branch;
    
    /**
     * Коммит.
     */
    private String commitSha;
    
    /**
     * Сообщение коммита.
     */
    private String commitMessage;
    
    /**
     * Стадии пайплайна.
     */
    private List<StageMetrics> stages;
    
    /**
     * URL пайплайна.
     */
    private String webUrl;

    /**
     * Статус пайплайна.
     */
    public enum PipelineStatus {
        PENDING,
        RUNNING,
        SUCCESS,
        FAILED,
        CANCELLED,
        SKIPPED
    }

    /**
     * Метрики отдельной стадии.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StageMetrics {
        private String name;
        private PipelineStatus status;
        private Instant startTime;
        private Instant endTime;
        private long durationSeconds;
    }
}