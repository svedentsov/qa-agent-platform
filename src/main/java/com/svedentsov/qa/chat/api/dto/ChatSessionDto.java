package com.svedentsov.qa.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "DTO для сессии чата")
public record ChatSessionDto(
        UUID sessionId,
        String chatName,
        String lastMessageContent,

        @Schema(description = "Время последнего сообщения или обновления чата", type = "string", format = "date-time")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime lastMessageTimestamp,

        boolean pinned,

        UUID activeBranchId,

        Map<String, String> activeBranches
) {
    public static ChatSessionDto fromEntity(ChatSession entity) {
        String content = (entity.getLastMessage() != null) ? entity.getLastMessage().getContent() : null;

        OffsetDateTime timestamp = entity.getCreatedAt();
        if (entity.getLastMessage() != null) {
            timestamp = entity.getLastMessage().getCreatedAt();
        } else if (timestamp == null) {
            timestamp = entity.getUpdatedAt();
        }

        Map<String, String> branches = entity.getActiveBranches().entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> String.valueOf(entry.getValue())
                ));

        return new ChatSessionDto(
                entity.getSessionId(),
                entity.getChatName(),
                content,
                timestamp,
                Boolean.TRUE.equals(entity.getPinned()),
                entity.getActiveBranchId(),
                branches
        );
    }

    @Schema(description = "DTO для обновления имени чата")
    public record UpdateRequest(
            @NotBlank @Size(min = 1, max = 255)
            String newName
    ) {
    }

    @Schema(description = "DTO для выбора активной ветки")
    public record UpdateActiveBranchRequest(
            UUID parentMessageId,
            @NotNull UUID activeChildId
    ) {
    }

    public record ActiveBranchResponse(
            @NotNull UUID activeBranchId
    ) {
    }

    public record BranchOption(
            @NotNull UUID branchId,
            UUID parentBranchId,
            UUID forkPointTurnId,
            boolean forkPointInclusive,
            boolean active,
            @NotNull UUID assistantMessageId,
            @NotNull OffsetDateTime createdAt
    ) {
    }

    @Schema(description = "DTO для закрепления чата")
    public record PinRequest(
            @NotNull Boolean pinned
    ) {
    }
}
