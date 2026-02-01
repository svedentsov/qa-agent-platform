package com.example.ragollama.agent.knowledgegraph.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Результат структурного анализа Java-файла")
public record CodeAnalysisResult(
        String filePath,
        List<MethodDetails> methods
) {
}
