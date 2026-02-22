package com.example.ragollama.agent.analytics.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Модель распределённого трейса.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DistributedTrace {
    
    /**
     * ID трейса.
     */
    private String traceId;
    
    /**
     * Root span.
     */
    private Map<String, Object> rootSpan;
    
    /**
     * Все spans в трейсе.
     */
    private List<TraceSpan> spans;
    
    /**
     * Общая длительность в мс.
     */
    private long totalDurationMs;
    
    /**
     * Участствующие сервисы.
     */
    private Set<String> services;
    
    /**
     * Ошибки в трейсе.
     */
    private List<TraceError> errors;
    
    /**
     * Критический путь.
     */
    private String criticalPath;
    
    /**
     * Временная метка начала.
     */
    private long startTimestamp;
    
    /**
     * Временная метка окончания.
     */
    private long endTimestamp;

    /**
     * Ошибка в трейсе.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TraceError {
        private String spanId;
        private String service;
        private String operation;
        private String errorMessage;
        private String errorType;
        private String stackTrace;
    }
}