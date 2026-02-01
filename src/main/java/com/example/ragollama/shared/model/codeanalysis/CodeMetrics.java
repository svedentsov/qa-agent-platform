package com.example.ragollama.shared.model.codeanalysis;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Ключевые метрики статического анализа кода")
public record CodeMetrics(
        int cyclomaticComplexity,
        int nPathComplexity,
        int lineCount
) {
}
