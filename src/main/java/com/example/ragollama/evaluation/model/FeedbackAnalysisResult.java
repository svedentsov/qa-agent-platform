package com.example.ragollama.evaluation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Результат анализа пользовательского фидбэка")
@JsonIgnoreProperties(ignoreUnknown = true)
public record FeedbackAnalysisResult(
        String reasoning,
        List<String> correctedDocumentIds
) {
}
