package com.svedentsov.qa.knowledge.decomposition.dto;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record KnowledgeDecompositionRunDto(
        UUID id,
        UUID fileId,
        String sourceType,
        UUID sourceId,
        UUID spaceId,
        UUID profileId,
        UUID profileVersionId,
        String runMode,
        Boolean previewOnly,
        Boolean generateDrafts,
        String status,
        String requestedBy,
        Integer totalFragments,
        Integer createdCount,
        Integer updatedCount,
        Integer skippedCount,
        Integer errorCount,
        String errorMessage,
        String qualityStatus,
        Double qualityScore,
        Long tokenInput,
        Long tokenOutput,
        BigDecimal llmCostEstimate,
        Integer categorySnapshotCount,
        String categorySnapshotHash,
        List<KnowledgeDecompositionRunCategorySnapshotDto> categorySnapshot,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        OffsetDateTime cancelledAt,
        String approvedBy,
        OffsetDateTime approvedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static KnowledgeDecompositionRunDto from(KnowledgeDecompositionRun run) {
        return new KnowledgeDecompositionRunDto(
                run.getId(),
                run.getFileId(),
                run.getSourceType(),
                run.getSourceId(),
                run.getSpaceId(),
                run.getProfileId(),
                run.getProfileVersionId(),
                run.getRunMode(),
                run.getPreviewOnly(),
                run.getGenerateDrafts(),
                run.getStatus(),
                run.getRequestedBy(),
                run.getTotalFragments(),
                run.getCreatedCount(),
                run.getUpdatedCount(),
                run.getSkippedCount(),
                run.getErrorCount(),
                run.getErrorMessage(),
                run.getQualityStatus(),
                run.getQualityScore(),
                run.getTokenInput(),
                run.getTokenOutput(),
                run.getLlmCostEstimate(),
                categorySnapshot(run).size(),
                categorySnapshotHash(run),
                categorySnapshot(run),
                run.getStartedAt(),
                run.getCompletedAt(),
                run.getCancelledAt(),
                run.getApprovedBy(),
                run.getApprovedAt(),
                run.getCreatedAt(),
                run.getUpdatedAt()
        );
    }

    public static KnowledgeDecompositionRunDto from(KnowledgeDecompositionRun run, Map<String, Object> config) {
        List<KnowledgeDecompositionRunCategorySnapshotDto> snapshot = categorySnapshot(config);
        return new KnowledgeDecompositionRunDto(
                run.getId(),
                run.getFileId(),
                run.getSourceType(),
                run.getSourceId(),
                run.getSpaceId(),
                run.getProfileId(),
                run.getProfileVersionId(),
                run.getRunMode(),
                run.getPreviewOnly(),
                run.getGenerateDrafts(),
                run.getStatus(),
                run.getRequestedBy(),
                run.getTotalFragments(),
                run.getCreatedCount(),
                run.getUpdatedCount(),
                run.getSkippedCount(),
                run.getErrorCount(),
                run.getErrorMessage(),
                run.getQualityStatus(),
                run.getQualityScore(),
                run.getTokenInput(),
                run.getTokenOutput(),
                run.getLlmCostEstimate(),
                snapshot.size(),
                categorySnapshotHash(snapshot),
                snapshot,
                run.getStartedAt(),
                run.getCompletedAt(),
                run.getCancelledAt(),
                run.getApprovedBy(),
                run.getApprovedAt(),
                run.getCreatedAt(),
                run.getUpdatedAt()
        );
    }

    private static List<KnowledgeDecompositionRunCategorySnapshotDto> categorySnapshot(KnowledgeDecompositionRun run) {
        return List.of();
    }

    private static List<KnowledgeDecompositionRunCategorySnapshotDto> categorySnapshot(Map<String, Object> config) {
        Object raw = config == null ? null : config.get("decompositionCategories");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .map(item -> new KnowledgeDecompositionRunCategorySnapshotDto(
                        stringValue(item.get("key")),
                        stringValue(item.get("name")),
                        stringValue(item.get("defaultFragmentType")),
                        stringValue(item.get("specVersion")),
                        stringValue(item.get("specHash"))
                ))
                .toList();
    }

    private static String categorySnapshotHash(KnowledgeDecompositionRun run) {
        return null;
    }

    private static String categorySnapshotHash(List<KnowledgeDecompositionRunCategorySnapshotDto> snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return null;
        }
        String joined = snapshot.stream()
                .map(KnowledgeDecompositionRunCategorySnapshotDto::specHash)
                .filter(value -> value != null && !value.isBlank())
                .reduce((left, right) -> left + ":" + right)
                .orElse("");
        return joined.isBlank() ? null : Integer.toHexString(joined.hashCode());
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
