package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionAuditLog;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionAuditLogDto(
        UUID id,
        UUID runId,
        String actionType,
        String actor,
        String targetType,
        UUID targetId,
        String summary,
        Map<String, Object> payload,
        OffsetDateTime createdAt
) {
    public static KnowledgeDecompositionAuditLogDto from(
            KnowledgeDecompositionAuditLog log,
            Map<String, Object> payload) {

        return new KnowledgeDecompositionAuditLogDto(
                log.getId(),
                log.getRunId(),
                log.getActionType(),
                log.getActor(),
                log.getTargetType(),
                log.getTargetId(),
                log.getSummary(),
                payload,
                log.getCreatedAt()
        );
    }
}
