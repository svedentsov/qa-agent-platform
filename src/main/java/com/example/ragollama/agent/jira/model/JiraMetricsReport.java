package com.example.ragollama.agent.jira.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Отчёт по метрикам Jira проекта.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JiraMetricsReport {
    
    /**
     * Общее количество задач.
     */
    private int totalIssues;
    
    /**
     * Средний Cycle Time (дни).
     * Время от начала работы до завершения.
     */
    private double avgCycleTimeDays;
    
    /**
     * Средний Lead Time (дни).
     * Время от создания до завершения.
     */
    private double avgLeadTimeDays;
    
    /**
     * Throughput - количество завершённых задач в неделю.
     */
    private int throughputPerWeek;
    
    /**
     * Среднее время в каждом статусе (дни).
     */
    private Map<String, Double> avgTimeInStatus;
    
    /**
     * Распределение задач по типам.
     */
    private Map<String, Integer> issuesByType;
    
    /**
     * Распределение задач по приоритетам.
     */
    private Map<String, Integer> issuesByPriority;
    
    /**
     * Распределение задач по статусам.
     */
    private Map<String, Integer> issuesByStatus;
    
    /**
     * Метрики по исполнителям.
     */
    private Map<String, AssigneeMetrics> assigneeMetrics;
    
    /**
     * Количество просроченных задач.
     */
    private int overdueIssues;
    
    /**
     * Количество задач в блоке.
     */
    private int blockedIssues;
    
    /**
     * Количество багов.
     */
    private int bugCount;
    
    /**
     * Bug rate.
     */
    private double bugRate;
    
    /**
     * Средний возраст открытых задач (дни).
     */
    private double avgAgeOfOpenIssues;

    /**
     * Метрики по исполнителю.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssigneeMetrics {
        private String username;
        private String displayName;
        private int assignedIssues;
        private int completedIssues;
        private double avgCycleTime;
        private double avgLeadTime;
    }
}