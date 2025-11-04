package com.example.ragollama.chat.api.dto;

import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.evaluation.model.ValidationReport;
import com.example.ragollama.monitoring.model.RagAuditLog;
import com.example.ragollama.optimization.model.TrustScoreReport;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * DTO для одного сообщения в чате, обогащенного полным контекстом RAG-взаимодействия.
 * <p>
 * Этот record является частью публичного API и агрегирует данные как из самого
 * сообщения, так и из связанной с ним аудиторской записи для предоставления
 * клиенту исчерпывающей информации.
 *
 * @param id                    ID сообщения.
 * @param parentId              ID родительского сообщения (для ветвления).
 * @param role                  Роль автора (USER или ASSISTANT).
 * @param content               Текст сообщения.
 * @param createdAt             Время создания.
 * @param taskId                ID асинхронной задачи, сгенерировавшей сообщение.
 * @param sourceCitations       Список источников, использованных для ответа.
 * @param queryFormationHistory История трансформации запроса.
 * @param finalPrompt           Финальный промпт, отправленный в LLM.
 * @param trustScoreReport      Отчет об оценке доверия к ответу.
 * @param validationReport      Отчет от AI-критика о качестве ответа.
 */
@Schema(description = "DTO для одного сообщения в чате с полным RAG-контекстом")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatMessageDto(
        UUID id,
        UUID parentId,
        MessageRole role,
        String content,
        OffsetDateTime createdAt,
        UUID taskId,
        List<SourceCitation> sourceCitations,
        List<QueryFormationStep> queryFormationHistory,
        String finalPrompt,
        TrustScoreReport trustScoreReport,
        ValidationReport validationReport
) {
    /**
     * Фабричный метод для создания DTO из базовой сущности сообщения.
     * Используется для простых сообщений (например, от пользователя).
     *
     * @param entity Сущность сообщения из БД.
     * @return DTO сообщения без RAG-контекста.
     */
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

    /**
     * Фабричный метод для создания обогащенного DTO из сущности сообщения и аудиторской записи.
     *
     * @param message  Сущность сообщения.
     * @param auditLog Аудиторская запись, соответствующая сообщению.
     * @return DTO сообщения с полным RAG-контекстом.
     */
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
