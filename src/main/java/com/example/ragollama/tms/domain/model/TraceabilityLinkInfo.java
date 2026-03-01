package com.example.ragollama.tms.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Информация о связи между тест-кейсом и требованием для трассируемости.
 * Value object для чтения, не является entity.
 */
@Schema(description = "Информация о связи между тест-кейсом и требованием")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TraceabilityLinkInfo(
        @Schema(description = "Идентификатор тест-кейса")
        String testCaseId,
        
        @Schema(description = "Идентификатор требования")
        String requirementId,
        
        @Schema(description = "Название требования")
        String requirementTitle,
        
        @Schema(description = "Тип покрытия: FULL, PARTIAL, NONE")
        String coverageType,
        
        @Schema(description = "Уровень доверия связи (0.0 - 1.0)")
        double confidence
) {
}