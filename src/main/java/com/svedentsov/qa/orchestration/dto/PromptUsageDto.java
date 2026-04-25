package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.UUID;

@Schema(description = "Metadata about a user prompt applied to a chat message")
public record PromptUsageDto(
        @Schema(description = "User prompt ID")
        @NotNull
        UUID promptId,

        @Schema(description = "Prompt name at the time of use")
        @Size(max = 255)
            String promptName,

            @Schema(description = "Variable values used to render the prompt")
            Map<String, Object> variables,

            @Schema(description = "Client-side hash of the rendered prompt content")
            @Size(max = 128)
            String renderedContentHash,

            @Schema(description = "How the prompt was inserted into the chat draft: insert, replace, or send")
            @Size(max = 32)
            String insertMode
    ) {
    }
