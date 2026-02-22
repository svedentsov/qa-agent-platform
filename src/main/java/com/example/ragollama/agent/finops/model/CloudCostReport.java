package com.example.ragollama.agent.finops.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Отчёт о затратах на облачную инфраструктуру.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudCostReport {
    
    /**
     * Общая сумма затрат за период.
     */
    private double totalCost;
    
    /**
     * Валюта (USD, EUR, RUB).
     */
    @Builder.Default
    private String currency = "USD";
    
    /**
     * Детализация затрат по категориям.
     */
    private List<CostBreakdown> breakdown;
    
    /**
     * Сервис с наибольшими затратами.
     */
    private String topService;
    
    /**
     * Затраты на топ-сервис.
     */
    private double topServiceCost;
    
    /**
     * Тренд затрат (increasing, decreasing, stable).
     */
    private String trend;
    
    /**
     * Процент изменения по сравнению с предыдущим периодом.
     */
    private double percentChange;
    
    /**
     * Затраты за предыдущий период.
     */
    private double previousPeriodCost;
    
    /**
     * Прогноз на следующий месяц.
     */
    private double forecastCost;
    
    /**
     * Рекомендации по оптимизации.
     */
    private List<CostOptimizationRecommendation> recommendations;
    
    /**
     * Идентификатор облака/проекта.
     */
    private String projectId;
    
    /**
     * Имя облака/аккаунта.
     */
    private String accountName;
}