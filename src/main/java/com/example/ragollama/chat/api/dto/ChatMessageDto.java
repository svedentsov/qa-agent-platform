package com.example.ragollama.chat.api.dto;

import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.evaluation.model.ValidationReport;
import com.example.ragollama.monitoring.model.RagAuditLog;
import com.example.ragollama.optimization.model.TrustScoreReport;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * DTO для одного сообщения в чате, обогащенного полным контекстом RAG-взаимодействия.
 */
@Schema(description = "DTO для одного сообщения в чате с полным RAG-контекстом")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatMessageDto(
        UUID id,
        UUID parentId,
        MessageRole role,
        String content,

        @Schema(description = "Дата создания сообщения", type = "string", format = "date-time")
        @JsonFormat(shape = JsonFormat.Shape.STRING) // ПРИНУДИТЕЛЬНО ISO-8601
        OffsetDateTime createdAt,

        UUID taskId,
        List<SourceCitation> sourceCitations,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        TrustScoreReport trustScoreReport,
        ValidationReport validationReport
) {
    public static ChatMessageDto fromEntity(ChatMessage entity) {
        return new ChatMessageDto(
                entity.getId(),
                entity.getParentId(),
                entity.getRole(),
                entity.getContent(),
                entity.getCreatedAt(),
                entity.getTaskId(),
                null, null, entity.getFinalPrompt(), null, null
        );
    }

    public static ChatMessageDto fromEntityWithAudit(ChatMessage message, RagAuditLog auditLog) {
        return new ChatMessageDto(
                message.getId(),
                message.getParentId(),
                message.getRole(),
                message.getContent(),
                message.getCreatedAt(),
                message.getTaskId(),
                auditLog.getSourceCitations(),
                auditLog.getQueryFormationHistory(),
                auditLog.getFinalPrompt(),
                null,
                null
        );
    }
}
