package com.example.ragollama.agent.buganalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Результат анализа на дубликаты")
@JsonIgnoreProperties(ignoreUnknown = true)
public record DuplicateAnalysisResult(
        @Schema(description = "Вердикт: является ли отчет дубликатом")
        boolean isDuplicate,

        @Schema(description = "Список ID (sourceName) потенциальных дубликатов")
        List<String> duplicateCandidates
) {
}
