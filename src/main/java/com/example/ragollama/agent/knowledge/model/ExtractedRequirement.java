package com.example.ragollama.agent.knowledge.model;

import java.util.List;

/**
 * Модель извлеченного требования из документации.
 */
public record ExtractedRequirement(
        String id,
        String title,
        String description,
        String type,           // FUNCTIONAL, BUSINESS_RULE, API_ENDPOINT, USER_SCENARIO
        String priority,       // HIGH, MEDIUM, LOW
        String source,         // Источник в документе
        List<String> acceptanceCriteria,
        List<String> relatedEntities,
        String rawText
) {
    /**
     * Создает требование с минимальными данными.
     */
    public static ExtractedRequirement simple(String id, String title, String type, String description) {
        return new ExtractedRequirement(
                id,
                title,
                description,
                type,
                "MEDIUM",
                "",
                List.of(),
                List.of(),
                description
        );
    }
}
