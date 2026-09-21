package com.svedentsov.qa.monitoring.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(description = "DTO для отправки обратной связи по RAG-ответу")
public record FeedbackRequest(
        @Schema(description = "ID проекта-владельца ответа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        UUID projectId,

        @Schema(description = "ID запроса из заголовка X-Request-ID", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String requestId,

        @Schema(description = "Был ли ответ полезен?", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        Boolean isHelpful,

        @Schema(description = "Опциональный комментарий пользователя")
        @Size(max = 2048)
        String comment
) {
}
