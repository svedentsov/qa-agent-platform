package com.example.ragollama.ingestion.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(description = "DTO ответа на постановку задачи в очередь")
public record JobSubmissionResponse(
        @Schema(description = "Уникальный ID, присвоенный задаче для отслеживания", example = "a1b2c3d4-e5f6-7890-1234-567890abcdef")
        UUID jobId
) {
}
