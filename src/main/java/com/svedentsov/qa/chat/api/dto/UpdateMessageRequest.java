package com.svedentsov.qa.chat.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.MAX_USER_MESSAGE_CHARACTERS;
import static com.svedentsov.qa.assistant.contract.AssistantInputLimits.USER_MESSAGE_TOO_LONG;

@Schema(description = "DTO для обновления содержимого сообщения")
public record UpdateMessageRequest(
        @Schema(
                description = "Новый текст сообщения",
                requiredMode = Schema.RequiredMode.REQUIRED,
                maxLength = MAX_USER_MESSAGE_CHARACTERS
        )
        @NotBlank(message = "Содержимое не может быть пустым")
        @Size(
                max = MAX_USER_MESSAGE_CHARACTERS,
                message = USER_MESSAGE_TOO_LONG
        )
        String newContent
) {
}
