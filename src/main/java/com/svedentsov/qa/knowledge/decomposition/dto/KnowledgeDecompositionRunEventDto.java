package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRunEvent;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionRunEventDto(
        UUID id,
        UUID runId,
        String stage,
        String status,
        String message,
        Map<String, Object> payload,
        OffsetDateTime createdAt
) {
    public static KnowledgeDecompositionRunEventDto from(
            KnowledgeDecompositionRunEvent event,
            Map<String, Object> payload) {

        return new KnowledgeDecompositionRunEventDto(
                event.getId(),
                event.getRunId(),
                event.getStage(),
                event.getStatus(),
                event.getMessage(),
                payload,
                event.getCreatedAt()
        );
    }
}
