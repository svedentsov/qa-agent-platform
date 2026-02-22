package com.example.ragollama.agent.feedback.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Отчёт по пользовательскому фидбэку.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserFeedbackReport {
    
    private int totalCount;
    private int negativeCount;
    private int neutralCount;
    private int positiveCount;
    private double averageRating;
    private double knowledgeGapRate;
    private List<FeedbackItem> feedbackItems;
    private List<String> topIssues;
    private Map<String, Integer> feedbackByCategory;
    private Map<String, Integer> feedbackBySource;
    private List<String> knowledgeGaps;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FeedbackItem {
        private String id;
        private String userId;
        private String query;
        private String response;
        private int rating;
        private String comment;
        private String category;
        private String source;
        private boolean isKnowledgeGap;
        private long timestamp;
    }
}