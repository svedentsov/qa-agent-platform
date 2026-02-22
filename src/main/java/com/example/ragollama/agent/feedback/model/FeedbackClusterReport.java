package com.example.ragollama.agent.feedback.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Отчёт по кластеризации фидбэка.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeedbackClusterReport {
    
    private List<FeedbackCluster> clusters;
    private List<String> topThemes;
    private List<String> outliers;
    private int totalItems;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FeedbackCluster {
        private String id;
        private String label;
        private String description;
        private List<String> keywords;
        private int itemCount;
        private double avgRating;
        private double sentiment;
        private List<String> sampleFeedback;
        private Map<String, Object> metadata;
    }
}