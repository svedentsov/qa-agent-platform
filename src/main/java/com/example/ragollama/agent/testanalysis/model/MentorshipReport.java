package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Полный отчет-ревью от AI-наставника по тестированию")
@JsonIgnoreProperties(ignoreUnknown = true)
public record MentorshipReport(
        @Schema(description = "Общий фидбэк и выводы")
        String overallFeedback,
        @Schema(description = "Детальный разбор по аспектам")
        List<MentorshipFinding> detailedFindings,
        @Schema(description = "Предложенная эталонная версия кода")
        String suggestedCode
) {
}
