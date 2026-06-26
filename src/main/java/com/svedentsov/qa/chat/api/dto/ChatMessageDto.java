package com.svedentsov.qa.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.evaluation.model.ValidationReport;
import com.svedentsov.qa.monitoring.model.RagAuditLog;
import com.svedentsov.qa.optimization.model.TrustScoreReport;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "DTO для одного сообщения в чате с полным RAG-контекстом и вложениями")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatMessageDto(
        UUID id,
        UUID parentId,
        MessageRole role,
        String content,

        @Schema(description = "Дата создания сообщения", type = "string", format = "date-time")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        OffsetDateTime createdAt,

        UUID taskId,
        String requestId,
        List<SourceCitation> sourceCitations,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        TrustScoreReport trustScoreReport,
        ValidationReport validationReport,
        GenerationStatsDto generationStats,
        List<Map<String, String>> attachments,
        List<PromptUsageDto> promptUsages,
        List<Map<String, Object>> workflowTrace,
        InteractionMode interactionMode
) {
    @Schema(description = "Метрики генерации ответа")
    public record GenerationStatsDto(
            String model,
            Integer totalTokens,
            Long durationMs,
            Double tokensPerSecond,
            boolean tokenMetricsApplicable
    ) {
    }

    public static ChatMessageDto fromEntity(ChatMessage entity) {
        return createDto(entity, null, entity.getSourceCitations(), null, null, null, null);
    }

    public static ChatMessageDto fromEntityWithAudit(ChatMessage message, RagAuditLog auditLog) {
        return createDto(
                message,
                auditLog.getRequestId(),
                effectiveCitations(message, auditLog.getSourceCitations()),
                auditLog.getQueryFormationHistory(),
                auditLog.getFinalPrompt(),
                null,
                null
        );
    }

    private static ChatMessageDto createDto(
            ChatMessage entity,
            String requestId,
            List<SourceCitation> citations,
            List<QueryFormationStep> history,
            String auditPrompt,
            TrustScoreReport trustReport,
            ValidationReport validationReport
    ) {
        GenerationStatsDto stats = generationStats(entity);
        String finalPromptToUse = auditPrompt != null ? auditPrompt : entity.getFinalPrompt();
        return new ChatMessageDto(
                entity.getId(),
                entity.getParentId(),
                entity.getRole(),
                entity.getContent(),
                entity.getCreatedAt(),
                entity.getTaskId(),
                requestId,
                citations,
                history,
                finalPromptToUse,
                trustReport,
                validationReport,
                stats,
                entity.getAttachments(),
                entity.getPromptUsages(),
                entity.getWorkflowTrace(),
                entity.getInteractionMode()
        );
    }

    private static GenerationStatsDto generationStats(ChatMessage entity) {
        String model = entity.getModelName() != null && !entity.getModelName().isBlank()
                ? entity.getModelName()
                : null;
        Integer totalTokens = entity.getTotalTokens() != null && entity.getTotalTokens() > 0
                ? entity.getTotalTokens()
                : null;
        Long durationMs = entity.getDurationMs() != null && entity.getDurationMs() > 0
                ? entity.getDurationMs()
                : null;
        Double speed = null;
        if (totalTokens != null && durationMs != null && durationMs > 0) {
            speed = (double) totalTokens / (durationMs / 1000.0);
        }
        if (model == null && totalTokens == null && durationMs == null) {
            return null;
        }
        return new GenerationStatsDto(model, totalTokens, durationMs, speed, totalTokens != null);
    }

    private static List<SourceCitation> effectiveCitations(ChatMessage message, List<SourceCitation> auditCitations) {
        if (auditCitations != null && !auditCitations.isEmpty()) {
            return auditCitations;
        }
        return message.getSourceCitations();
    }
}
