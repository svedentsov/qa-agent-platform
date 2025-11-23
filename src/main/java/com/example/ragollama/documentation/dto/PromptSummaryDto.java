package com.example.ragollama.documentation.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "DTO с краткой информацией о промпте")
public record PromptSummaryDto(
        String name,
        String content
) {
}
