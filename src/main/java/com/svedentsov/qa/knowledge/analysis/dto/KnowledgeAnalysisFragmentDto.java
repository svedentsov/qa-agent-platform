package com.svedentsov.qa.knowledge.analysis.dto;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record KnowledgeAnalysisFragmentDto(
        UUID id,
        UUID runId,
        UUID knowledgePageId,
        UUID sourcePageId,
        UUID sourceFileId,
        UUID categoryId,
        String fragmentId,
        String categoryKey,
        String fragmentType,
        String title,
        String content,
        String sourcePath,
        Integer sourceOrder,
        String sourceSnippet,
        String contentHash,
        Boolean testModelSource,
        String priority,
        Double confidence,
        Double testabilityScore,
        Double riskScore,
        String reviewStatus,
        Map<String, Object> metadata,
        Map<String, Object> artifactPayload,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
    public static KnowledgeAnalysisFragmentDto from(
            KnowledgeAnalysisFragment fragment,
            Map<String, Object> metadata) {

        return new KnowledgeAnalysisFragmentDto(
                fragment.getId(),
                fragment.getRunId(),
                fragment.getKnowledgePageId(),
                fragment.getSourcePageId(),
                fragment.getSourceFileId(),
                fragment.getCategoryId(),
                fragment.getFragmentId(),
                fragment.getCategoryKey(),
                fragment.getFragmentType(),
                fragment.getTitle(),
                fragment.getContent(),
                fragment.getSourcePath(),
                fragment.getSourceOrder(),
                fragment.getSourceSnippet(),
                fragment.getContentHash(),
                fragment.getTestModelSource(),
                fragment.getPriority(),
                fragment.getConfidence(),
                fragment.getTestabilityScore(),
                fragment.getRiskScore(),
                fragment.getReviewStatus(),
                metadata,
                Map.of(),
                fragment.getCreatedAt(),
                fragment.getUpdatedAt()
        );
    }

    public static KnowledgeAnalysisFragmentDto from(
            KnowledgeAnalysisFragment fragment,
            Map<String, Object> metadata,
            Map<String, Object> artifactPayload) {

        return new KnowledgeAnalysisFragmentDto(
                fragment.getId(),
                fragment.getRunId(),
                fragment.getKnowledgePageId(),
                fragment.getSourcePageId(),
                fragment.getSourceFileId(),
                fragment.getCategoryId(),
                fragment.getFragmentId(),
                fragment.getCategoryKey(),
                fragment.getFragmentType(),
                fragment.getTitle(),
                fragment.getContent(),
                fragment.getSourcePath(),
                fragment.getSourceOrder(),
                fragment.getSourceSnippet(),
                fragment.getContentHash(),
                fragment.getTestModelSource(),
                fragment.getPriority(),
                fragment.getConfidence(),
                fragment.getTestabilityScore(),
                fragment.getRiskScore(),
                fragment.getReviewStatus(),
                metadata,
                artifactPayload == null ? Map.of() : artifactPayload,
                fragment.getCreatedAt(),
                fragment.getUpdatedAt()
        );
    }
}
