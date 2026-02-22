package com.example.ragollama.agent.git.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Отчёт по метрикам Git репозитория.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GitMetricsReport {
    
    /**
     * Общее количество PR.
     */
    private int totalPRs;
    
    /**
     * Количество слитых PR.
     */
    private int mergedPRs;
    
    /**
     * Количество открытых PR.
     */
    private int openPRs;
    
    /**
     * Количество закрытых (без merge) PR.
     */
    private int closedPRs;
    
    /**
     * Среднее время ревью в часах.
     */
    private double avgReviewTimeHours;
    
    /**
     * Средний размер PR в строках.
     */
    private double avgPRSize;
    
    /**
     * Merge rate (0.0 - 1.0).
     */
    private double mergeRate;
    
    /**
     * Среднее количество комментариев на PR.
     */
    private double avgCommentsPerPR;
    
    /**
     * Метрики по авторам.
     */
    private Map<String, AuthorMetrics> authorMetrics;
    
    /**
     * Топ активных авторов.
     */
    private List<String> topAuthors;
    
    /**
     * Среднее время до первого ревью.
     */
    private double avgTimeToFirstReviewHours;
    
    /**
     * Среднее количество reviewers на PR.
     */
    private double avgReviewersPerPR;
    
    /**
     * Количество stale PR (без активности > 7 дней).
     */
    private int stalePRs;
    
    /**
     * PR с конфликтами.
     */
    private int prsWithConflicts;
    
    /**
     * PR, превысившие SLA.
     */
    private int prsExceedingSLA;

    /**
     * Метрики автора.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AuthorMetrics {
        private String username;
        private int prsCreated;
        private int prsMerged;
        private int prsReviewed;
        private double avgPRSize;
        private double mergeRate;
    }
}