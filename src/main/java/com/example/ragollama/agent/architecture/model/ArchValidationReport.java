package com.example.ragollama.agent.architecture.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о проверке архитектурной консистентности")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ArchValidationReport(
        @Schema(description = "Общий вердикт о консистентности")
        String overallStatus,
        @Schema(description = "Список обнаруженных архитектурных нарушений")
        List<ArchViolation> violations
) {
}
