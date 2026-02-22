package com.example.ragollama.agent.metrics.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DORA метрики (DevOps Research and Assessment).
 * Четыре ключевые метрики эффективности разработки.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DoraMetrics {
    
    /**
     * Частота развёртываний (deployments per day).
     * Показывает, как часто код развёртывается в production.
     */
    private double deploymentFrequency;
    
    /**
     * Время от коммита до production (в секундах).
     * Lead Time for Changes - время от коммита до успешного развёртывания.
     */
    private long leadTimeForChanges;
    
    /**
     * Среднее время восстановления (в секундах).
     * Mean Time to Recovery - время от инцидента до восстановления сервиса.
     */
    private long meanTimeToRecovery;
    
    /**
     * Доля неудачных изменений (0.0 - 1.0).
     * Change Failure Rate - процент развёртываний, вызвавших инциденты.
     */
    private double changeFailureRate;
    
    /**
     * Общее количество развёртываний за период.
     */
    private int totalDeployments;
    
    /**
     * Количество неудачных развёртываний.
     */
    private int failedDeployments;
    
    /**
     * Количество инцидентов.
     */
    private int totalIncidents;
    
    /**
     * Средняя длительность пайплайна (в секундах).
     */
    private long averagePipelineDuration;
    
    /**
     * Уровень зрелости DORA.
     * Low, Medium, High, Elite.
     */
    private DoraMaturityLevel maturityLevel;
    
    /**
     * Оценка по шкале DORA (0-100).
     */
    private int score;

    /**
     * Определяет уровень зрелости на основе метрик.
     */
    public DoraMaturityLevel calculateMaturityLevel() {
        int points = 0;
        
        // Deployment Frequency scoring
        if (deploymentFrequency >= 1) points += 25;        // Multiple deploys per day
        else if (deploymentFrequency >= 1.0/7) points += 20; // Weekly
        else if (deploymentFrequency >= 1.0/30) points += 15; // Monthly
        else points += 5;                                   // Less than monthly
        
        // Lead Time scoring
        if (leadTimeForChanges < 3600) points += 25;        // Less than 1 hour
        else if (leadTimeForChanges < 86400) points += 20;  // Less than 1 day
        else if (leadTimeForChanges < 604800) points += 15; // Less than 1 week
        else points += 5;                                   // More than 1 week
        
        // MTTR scoring
        if (meanTimeToRecovery < 3600) points += 25;        // Less than 1 hour
        else if (meanTimeToRecovery < 86400) points += 20;  // Less than 1 day
        else if (meanTimeToRecovery < 604800) points += 15; // Less than 1 week
        else points += 5;                                   // More than 1 week
        
        // Change Failure Rate scoring
        if (changeFailureRate <= 0.15) points += 25;        // 0-15%
        else if (changeFailureRate <= 0.30) points += 20;   // 16-30%
        else if (changeFailureRate <= 0.45) points += 15;   // 31-45%
        else points += 5;                                   // >45%
        
        this.score = points;
        
        if (points >= 90) return DoraMaturityLevel.ELITE;
        if (points >= 70) return DoraMaturityLevel.HIGH;
        if (points >= 50) return DoraMaturityLevel.MEDIUM;
        return DoraMaturityLevel.LOW;
    }
}