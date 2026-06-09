package com.svedentsov.qa.knowledge.artifact.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ArtifactBatchQualityReportDto(
        UUID batchId,
        UUID sourcePageId,
        String sourcePageTitle,
        String status,
        String stage,
        Integer totalRuns,
        Integer previewReadyRuns,
        Integer needsReviewRuns,
        Integer failedRuns,
        Double averageQualityScore,
        List<StatusCountDto> statusCounts,
        List<ValidatorIssueDto> topValidators,
        List<TemplateIssueDto> topTemplates,
        List<ReviewReasonDto> reviewReasons,
        List<RunReviewReasonDto> runReasons,
        List<RecoveryIssueDto> recoveryIssues,
        List<String> sourcePrepWarnings,
        QualityComparisonDto comparison,
        String markdown
) {

    public record StatusCountDto(
            String status,
            long count
    ) {
    }

    public record ValidatorIssueDto(
            String validatorKey,
            String status,
            String severity,
            long count
    ) {
    }

    public record TemplateIssueDto(
            String templateKey,
            String artifactType,
            String status,
            long blockingIssues,
            long warnings
    ) {
    }

    public record RecoveryIssueDto(
            UUID runId,
            String templateKey,
            String artifactType,
            String status,
            String errorMessage
    ) {
    }

    public record ReviewReasonDto(
            String reasonKey,
            String label,
            String severity,
            long count,
            List<String> validatorKeys
    ) {
    }

    public record RunReviewReasonDto(
            UUID runId,
            String templateKey,
            String artifactType,
            List<String> reasonKeys
    ) {
    }

    public record QualityComparisonDto(
            UUID previousBatchId,
            OffsetDateTime previousCreatedAt,
            String previousStatus,
            String previousStage,
            Integer previousTotalRuns,
            Integer previousPreviewReadyRuns,
            Integer previousNeedsReviewRuns,
            Integer previousFailedRuns,
            Double previousAverageQualityScore,
            Integer previewReadyDelta,
            Integer needsReviewDelta,
            Integer failedDelta,
            Double averageQualityScoreDelta,
            List<String> newTopValidators,
            List<String> resolvedTopValidators
    ) {
    }
}
