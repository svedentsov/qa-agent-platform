package com.svedentsov.qa.knowledge.analysis.dto;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragmentRelation;

import java.time.OffsetDateTime;
import java.util.UUID;

public record KnowledgeAnalysisFragmentRelationDto(
        UUID id,
        UUID runId,
        UUID sourceFragmentId,
        UUID targetFragmentId,
        String relationType,
        Double confidence,
        String reason,
        OffsetDateTime createdAt
) {
    public static KnowledgeAnalysisFragmentRelationDto from(KnowledgeAnalysisFragmentRelation relation) {
        return new KnowledgeAnalysisFragmentRelationDto(
                relation.getId(),
                relation.getRunId(),
                relation.getSourceFragmentId(),
                relation.getTargetFragmentId(),
                relation.getRelationType(),
                relation.getConfidence(),
                relation.getReason(),
                relation.getCreatedAt()
        );
    }
}
