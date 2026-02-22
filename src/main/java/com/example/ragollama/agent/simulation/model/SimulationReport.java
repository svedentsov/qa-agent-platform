package com.example.ragollama.agent.simulation.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Отчёт анализа симуляции.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulationReport {
    
    private String simulationId;
    private String simulationType;
    private String status;
    private long durationMs;
    private List<Finding> findings;
    private List<String> recommendations;
    private Map<String, MetricComparison> metricsComparison;
    private String conclusion;
    private double confidence;
    private Map<String, Object> metadata;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Finding {
        private String id;
        private String type;
        private String severity;
        private String description;
        private String location;
        private String impact;
        private List<String> evidence;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MetricComparison {
        private double baseline;
        private double actual;
        private double change;
        private double changePercentage;
        private String trend;
        private String status;
    }
}