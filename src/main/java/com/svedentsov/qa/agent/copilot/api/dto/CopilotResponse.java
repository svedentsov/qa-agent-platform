package com.svedentsov.qa.agent.copilot.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(description = "DTO для ответа от QA-помощника")
public record CopilotResponse(
        @Schema(description = "Ответ ассистента в формате Markdown")
        String responseMessage,

        @Schema(description = "ID сессии для продолжения диалога")
        UUID sessionId
) {
}
