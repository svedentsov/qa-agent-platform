package com.example.ragollama.agent.finops.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Рекомендация по оптимизации затрат.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CostOptimizationRecommendation {
    
    /**
     * Тип рекомендации.
     */
    private RecommendationType type;
    
    /**
     * Описание рекомендации.
     */
    private String description;
    
    /**
     * Потенциальная экономия.
     */
    private double potentialSavings;
    
    /**
     * Ресурс, к которому относится рекомендация.
     */
    private String resourceId;
    
    /**
     * Имя ресурса.
     */
    private String resourceName;
    
    /**
     * Приоритет (high, medium, low).
     */
    private String priority;
    
    /**
     * Усилия на внедрение (easy, medium, hard).
     */
    private String effort;

    /**
     * Тип рекомендации по оптимизации.
     */
    public enum RecommendationType {
        /**
         * Неиспользуемые ресурсы.
         */
        IDLE_RESOURCES,
        
        /**
         * Right-sizing ресурсов.
         */
        RIGHT_SIZING,
        
        /**
         * Reserved Instances / Savings Plans.
         */
        RESERVED_INSTANCES,
        
        /**
         * Spot Instances.
         */
        SPOT_INSTANCES,
        
        /**
         * Удаление неиспользуемых дисков.
         */
        UNATTACHED_DISKS,
        
        /**
         * Оптимизация сетевых затрат.
         */
        NETWORK_OPTIMIZATION,
        
        /**
         * Storage tiering.
         */
        STORAGE_TIERING,
        
        /**
         * Прочие рекомендации.
         */
        OTHER
    }
}