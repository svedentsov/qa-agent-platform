package com.example.ragollama.agent.feedback.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Отчёт о пробелах в знаниях.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgeGapReport {
    
    private List<KnowledgeGap> gaps;
    private List<String> topMissingTopics;
    private List<String> suggestedActions;
    private Map<String, Integer> gapFrequency;
    private int totalUnansweredQueries;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KnowledgeGap {
        private String id;
        private String query;
        private String topic;
        private int occurrenceCount;
        private List<String> similarQueries;
        private String suggestedContent;
        private double priority;
        private String category;
    }
}