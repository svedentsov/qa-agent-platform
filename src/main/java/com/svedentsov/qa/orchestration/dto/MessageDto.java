package com.svedentsov.qa.orchestration.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.springframework.ai.chat.messages.MessageType;

/**
 * Хранит компактный набор данных Message DTO, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Объект передачи данных для одного сообщения в истории чата")
public record MessageDto(
        @Schema(description = "Тип сообщения", requiredMode = Schema.RequiredMode.REQUIRED, example = "USER")
        @NotBlank
        String type,

        @Schema(description = "Текст сообщения", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String content
) {
    @JsonCreator
    public MessageDto(@JsonProperty("type") String type, @JsonProperty("content") String content) {
        this.type = MessageType.valueOf(type.toUpperCase()).getValue();
        this.content = content;
    }
}
