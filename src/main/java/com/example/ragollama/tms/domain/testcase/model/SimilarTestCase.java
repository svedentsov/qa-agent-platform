package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Похожий тест-кейс с метрикой схожести.
 */
@Schema(description = "Похожий тест-кейс с оценкой схожести")
@JsonIgnoreProperties(ignoreUnknown = true)
public record SimilarTestCase(
        @Schema(description = "ID тест-кейса")
        String id,

        @Schema(description = "Название тест-кейса")
        String title,

        @Schema(description = "Описание тест-кейса")
        String description,

        @Schema(description = "Тип тест-кейса")
        String type,

        @Schema(description = "Статус тест-кейса")
        String status,

        @Schema(description = "Оценка схожести (0.0 - 1.0)", example = "0.85")
        double similarityScore,

        @Schema(description = "Категория схожести")
        SimilarityCategory category,

        @Schema(description = "Общие теги")
        List<String> commonTags,

        @Schema(description = "Общие шаги")
        List<String> commonSteps,

        @Schema(description = "Обоснование схожести")
        String reasoning
) {
    public enum SimilarityCategory {
        EXACT_DUPLICATE,    // > 0.95 - почти точная копия
        SEMANTIC_DUPLICATE, // 0.85 - 0.95 - семантический дубликат
        HIGHLY_SIMILAR,     // 0.70 - 0.85 - высокая схожесть
        SIMILAR,            // 0.50 - 0.70 - похожий сценарий
        RELATED             // 0.30 - 0.50 - связанный тест
    }
}
