package com.example.ragollama.testcases.api.dto;

import java.util.UUID;

/**
 * DTO для пайплайнов генерации тест-кейсов.
 */
public final class PipelineDtos {

    private PipelineDtos() {
    }

    /**
     * Запрос на запуск пайплайна генерации.
     */
    public record PipelineGenerationRequest(
            UUID sourceId,
            PipelineOptions options
    ) {
    }

    /**
     * Опции пайплайна генерации.
     */
    public record PipelineOptions(
            boolean generateDrafts,
            boolean autoApprove,
            Integer targetCount
    ) {
    }

    /**
     * Запрос на запуск расширенного пайплайна.
     */
    public record EnhancedPipelineRequest(
            UUID sourceId,
            boolean includeReview,
            boolean includeSimilarityCheck,
            boolean includePriorityAnalysis
    ) {
    }
}