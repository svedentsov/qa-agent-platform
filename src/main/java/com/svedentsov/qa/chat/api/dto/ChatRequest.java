package com.svedentsov.qa.chat.api.dto;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

@Schema(description = "DTO для запроса в чат")
public record ChatRequest(
        @Schema(description = "Сообщение от пользователя", requiredMode = Schema.RequiredMode.REQUIRED, example = "Привет, как дела?")
        @NotBlank(message = "Сообщение не может быть пустым")
        @Size(max = 4096, message = "Сообщение не должно превышать 4096 символов")
        String message,

        @Schema(description = "Опциональный ID сессии для продолжения диалога", example = "123e4567-e89b-12d3-a456-426614174000")
        UUID sessionId,

        @Schema(description = "Опциональный ID родительского сообщения (если это регенерация)")
        UUID parentMessageId,

        @Schema(description = "Prompts applied to the user message")
        List<PromptUsageDto> promptUsages,

        @Schema(description = "Agents explicitly selected in the chat input")
        List<AgentInvocationDto> agentMentions,

        @Schema(description = "Опциональное имя LLM-модели для выполнения запроса")
        @Size(max = 128)
        String modelName,

        @Schema(description = "Режим обработки сообщения. CHAT - обычный чат, AGENT - агентский workflow")
        InteractionMode mode
) {
    public UniversalRequest toUniversalRequest() {
        return new UniversalRequest(
                this.message,
                this.sessionId,
                this.parentMessageId,
                null,
                null,
                null,
                null,
                null,
                null,
                this.promptUsages,
                this.agentMentions,
                this.modelName,
                this.mode
        );
    }
}
