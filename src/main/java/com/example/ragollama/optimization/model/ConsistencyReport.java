package com.example.ragollama.optimization.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о проверке консистентности между источниками знаний")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ConsistencyReport(
        @Schema(description = "Вердикт: являются ли данные консистентными")
        boolean isConsistent,

        @Schema(description = "Краткое резюме от AI-аналитика, объясняющее вердикт")
        String summary,

        @Schema(description = "Список всех найденных несоответствий и пробелов в знаниях")
        List<Finding> findings
) {

    @Schema(description = "Одно найденное несоответствие или пробел в знаниях")
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Finding(
            FindingType findingType,
            String description,
            List<String> conflictingSources,
            String recommendation
    ) {
    }

    @Schema(description = "Тип проблемы консистентности")
    public enum FindingType {
        CONTRADICTION,
        KNOWLEDGE_GAP
    }
}
