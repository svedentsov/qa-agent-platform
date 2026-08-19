package com.svedentsov.qa.chat.api.dto;

import com.svedentsov.qa.assistant.contract.AssistantAgentInvocation;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.MAX_USER_MESSAGE_CHARACTERS;
import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.USER_MESSAGE_TOO_LONG;

@Schema(description = "DTO для запроса в чат")
public record ChatRequest(
        @Schema(
                description = "Сообщение от пользователя",
                requiredMode = Schema.RequiredMode.REQUIRED,
                example = "Привет, как дела?",
                maxLength = MAX_USER_MESSAGE_CHARACTERS
        )
        @NotBlank(message = "Сообщение не может быть пустым")
        @Size(
                max = MAX_USER_MESSAGE_CHARACTERS,
                message = USER_MESSAGE_TOO_LONG
        )
        String message,

        @Schema(description = "Опциональный ID сессии для продолжения диалога", example = "123e4567-e89b-12d3-a456-426614174000")
        UUID sessionId,

        @Schema(description = "Опциональный ID родительского сообщения (если это регенерация)")
        UUID parentMessageId,

        @Schema(description = "Промпты, примененные к сообщению пользователя")
        List<AssistantPromptUsage> promptUsages,

        @Schema(description = "Агенты, явно выбранные в поле ввода чата")
        List<AssistantAgentInvocation> agentMentions,

        @Schema(description = "Опциональное имя LLM-модели для выполнения запроса")
        @Size(max = 128)
        String modelName,

        @Schema(description = "Режим обработки сообщения. CHAT - обычный чат, AGENT - агентский рабочий процесс")
        AssistantInteractionMode mode,

        @Schema(
                description = "Стабильный идентификатор пользовательского хода для безопасного повтора",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        @NotNull(message = "Идентификатор пользовательского хода обязателен")
        UUID clientTurnId
) {
    public ChatRequest {
        promptUsages = immutableList(promptUsages);
        agentMentions = immutableList(agentMentions);
    }

    /** Временный конструктор только для исходной совместимости внутренних вычислений. */
    public ChatRequest(
            String message,
            UUID sessionId,
            UUID parentMessageId,
            List<AssistantPromptUsage> promptUsages,
            List<AssistantAgentInvocation> agentMentions,
            String modelName,
            AssistantInteractionMode mode
    ) {
        this(message, sessionId, parentMessageId, promptUsages, agentMentions, modelName, mode, null);
    }

    public AssistantTurnRequest toAssistantTurnRequest() {
        return new AssistantTurnRequest(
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
                this.mode,
                this.clientTurnId
        );
    }

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
