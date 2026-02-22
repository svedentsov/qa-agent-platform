package com.example.ragollama.agent.finops.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Детализация затрат по категории.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CostBreakdown {
    
    /**
     * Название категории/сервиса.
     */
    private String name;
    
    /**
     * Сумма затрат.
     */
    private double cost;
    
    /**
     * Доля от общих затрат (0.0 - 1.0).
     */
    private double percentage;
    
    /**
     * Тип категории (service, region, resource, tag).
     */
    private String categoryType;
    
    /**
     * Дополнительные метаданные.
     */
    private java.util.Map<String, String> metadata;
}