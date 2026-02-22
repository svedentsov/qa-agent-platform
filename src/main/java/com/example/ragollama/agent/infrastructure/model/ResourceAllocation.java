package com.example.ragollama.agent.infrastructure.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Модель рекомендации по аллокации ресурсов.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResourceAllocation {
    
    private String service;
    private String environment;
    private String currentCpu;
    private String currentMemory;
    private int currentReplicas;
    private String recommendedCpu;
    private String recommendedMemory;
    private int recommendedReplicas;
    private double estimatedCost;
    private double currentCost;
    private double savingsPercentage;
    private List<ResourceMetric> metrics;
    private Map<String, Object> constraints;
    private String reasoning;
    private double confidence;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceMetric {
        private String name;
        private double currentValue;
        private double averageValue;
        private double peakValue;
        private String unit;
    }
}