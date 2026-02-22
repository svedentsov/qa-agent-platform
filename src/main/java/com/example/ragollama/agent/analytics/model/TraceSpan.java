package com.example.ragollama.agent.analytics.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Модель отдельного span в распределённом трейсе.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TraceSpan {
    
    /**
     * ID спана.
     */
    private String spanId;
    
    /**
     * ID родительского спана.
     */
    private String parentSpanId;
    
    /**
     * ID трейса.
     */
    private String traceId;
    
    /**
     * Название операции.
     */
    private String operationName;
    
    /**
     * Название сервиса.
     */
    private String serviceName;
    
    /**
     * Время начала (timestamp).
     */
    private long startTime;
    
    /**
     * Длительность в мс.
     */
    private long durationMs;
    
    /**
     * Теги спана.
     */
    private Map<String, String> tags;
    
    /**
     * Логи спана.
     */
    private java.util.List<SpanLog> logs;
    
    /**
     * Статус спана.
     */
    private SpanStatus status;
    
    /**
     * HTTP метод (если применимо).
     */
    private String httpMethod;
    
    /**
     * HTTP URL (если применимо).
     */
    private String httpUrl;
    
    /**
     * HTTP статус код.
     */
    private Integer httpStatusCode;
    
    /**
     * Тип спана.
     */
    private SpanKind kind;

    /**
     * Статус спана.
     */
    public enum SpanStatus {
        OK,
        ERROR,
        UNSET
    }

    /**
     * Тип спана.
     */
    public enum SpanKind {
        CLIENT,
        SERVER,
        PRODUCER,
        CONSUMER,
        INTERNAL
    }

    /**
     * Лог спана.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SpanLog {
        private long timestamp;
        private String event;
        private Map<String, String> attributes;
    }
}