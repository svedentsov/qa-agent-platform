package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Структурированное описание найденного дубликата тест-кейса")
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeduplicationResult(
        @Schema(description = "Идентификатор найденного дубликата")
        String duplicateSourceId,

        @Schema(description = "Объяснение от LLM, почему тест является дубликатом")
        String justification,

        @Schema(description = "Оценка семантической схожести от векторного поиска")
        Float similarityScore
) {
}
