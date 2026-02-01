package com.example.ragollama.ingestion.splitter;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Конфигурация для процесса разделения текста на чанки")
public record SplitterConfig(
        int chunkSize,
        int chunkOverlap,
        List<String> delimiters
) {
}
