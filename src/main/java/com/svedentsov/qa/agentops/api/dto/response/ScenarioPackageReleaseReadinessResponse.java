package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioPackageReleaseReadinessResponse(
        HeaderDto header,
        MetaStripDto meta,
        List<TabDto> tabs,
        ChangeSummaryDto changes,
        ApprovalProcessDto approval,
        List<ReleaseCheckDto> checks,
        AuditTimelineDto audit,
        CommentThreadDto comments,
        RollbackPlanDto rollbackPlan,
        PublicationReadinessDto readiness,
        EnvironmentPolicyDto environmentPolicy,
        CheckRunStatusDto checkRun,
        PublicationPreviewDto publicationPreview,
        List<PolicyEvaluationDto> policyEvaluations,
        List<ScenarioChangeDto> scenarioDiff,
        PublicationOptionsDto publicationOptions,
        List<PackageArtifactDto> artifacts,
        List<RelatedItemGroupDto> relatedItems,
        ActionStateDto actions
) {

    @Builder
    public record HeaderDto(
            UUID packageId,
            String code,
            String name,
            String description,
            String version,
            String lifecycleStatus,
            String approvalStatus,
            String targetEnvironment,
            String versionFingerprint,
            boolean published,
            OffsetDateTime generatedAt
    ) {
    }

    @Builder
    public record MetaStripDto(
            List<AffectedAgentDto> affectedAgents,
            int affectedAgentCount,
            Integer expectedRunsPerDay,
            BigDecimal expectedRunsDeltaPercent,
            OffsetDateTime createdAt,
            String createdBy,
            OffsetDateTime updatedAt,
            String updatedBy,
            String targetEnvironment,
            String targetRegion,
            List<String> tags
    ) {
    }

    @Builder
    public record AffectedAgentDto(
            String name,
            String level,
            String type
    ) {
    }

    @Builder
    public record TabDto(
            String code,
            String label,
            int count
    ) {
    }

    @Builder
    public record ChangeSummaryDto(
            int addedScenarios,
            int removedScenarios,
            int thresholdChanges,
            String riskImpact,
            int highRiskCount,
            int mediumRiskCount,
            BigDecimal costDeltaPercent,
            BigDecimal costDeltaDailyUsd,
            BigDecimal coverageDelta,
            BigDecimal coverageFrom,
            BigDecimal coverageTo
    ) {
    }

    @Builder
    public record ApprovalProcessDto(
            int requiredCount,
            int approvedCount,
            boolean complete,
            OffsetDateTime slaDueAt,
            boolean overdue,
            List<ReviewerDto> reviewers
    ) {
    }

    @Builder
    public record ReviewerDto(
            UUID id,
            String roleCode,
            String roleLabel,
            String reviewerId,
            String reviewerName,
            String status,
            boolean required,
            String comment,
            OffsetDateTime slaDueAt,
            OffsetDateTime actedAt
    ) {
    }

    @Builder
    public record ReleaseCheckDto(
            String code,
            String label,
            String status,
            String severity,
            boolean blocking,
            String details,
            int displayOrder,
            String policyRuleCode,
            String evidenceSummary,
            String remediation,
            String dataFreshnessStatus,
            OffsetDateTime evaluatedAt,
            List<ArtifactRefDto> artifactRefs,
            ActionLinkDto action
    ) {
    }

    @Builder
    public record ArtifactRefDto(
            String id,
            String name,
            String type,
            String uri
    ) {
    }

    @Builder
    public record ActionLinkDto(
            String label,
            String href,
            String actionCode
    ) {
    }

    @Builder
    public record AuditTimelineDto(
            List<AuditEventDto> events,
            int totalVisible
    ) {
    }

    @Builder
    public record AuditEventDto(
            String id,
            String source,
            String actor,
            String action,
            String summary,
            OffsetDateTime createdAt
    ) {
    }

    @Builder
    public record CommentThreadDto(
            int total,
            List<CommentDto> items
    ) {
    }

    @Builder
    public record CommentDto(
            UUID id,
            String authorId,
            String authorName,
            String authorRole,
            String commentType,
            String body,
            UUID parentCommentId,
            boolean resolved,
            OffsetDateTime createdAt,
            List<CommentDto> replies
    ) {
    }

    @Builder
    public record RollbackPlanDto(
            String targetVersion,
            String backupMode,
            String procedure,
            String testStatus,
            OffsetDateTime lastTestAt,
            boolean required,
            boolean blocking,
            String details
    ) {
    }

    @Builder
    public record PublicationReadinessDto(
            int score,
            int blockingIssueCount,
            int criticalRiskCount,
            int requiredActionCount,
            boolean canPublish,
            List<String> disabledReasons,
            List<DisabledActionDto> requiredActions
    ) {
    }

    @Builder
    public record EnvironmentPolicyDto(
            String environment,
            String strategy,
            boolean approvalRequired,
            boolean rollbackRequired,
            boolean scheduleAllowedBeforePublish,
            boolean scheduleAllowedBeforeChecks,
            int staleAfterDays,
            List<String> requiredReviewerRoles
    ) {
    }

    @Builder
    public record CheckRunStatusDto(
            String status,
            int progressPercent,
            String message,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt
    ) {
    }

    @Builder
    public record PublicationPreviewDto(
            String targetEnvironment,
            String strategy,
            String currentVersion,
            String nextVersion,
            String summary,
            List<String> effects,
            List<String> safeguards
    ) {
    }

    @Builder
    public record PolicyEvaluationDto(
            String code,
            String label,
            String status,
            String severity,
            String description,
            String remediation,
            List<String> evidence
    ) {
    }

    @Builder
    public record ScenarioChangeDto(
            String changeType,
            String scenarioCode,
            String scenarioName,
            String reason,
            String impact
    ) {
    }

    @Builder
    public record DisabledActionDto(
            String actionCode,
            String reason,
            String remediationLabel,
            String remediationActionCode
    ) {
    }

    @Builder
    public record PublicationOptionsDto(
            String targetEnvironment,
            String strategy,
            OffsetDateTime windowStart,
            OffsetDateTime windowEnd,
            boolean notificationsEnabled,
            String scheduleStatus
    ) {
    }

    @Builder
    public record PackageArtifactDto(
            String id,
            String name,
            String type,
            String uri,
            String sizeLabel,
            OffsetDateTime createdAt,
            Map<String, Object> metadata
    ) {
    }

    @Builder
    public record RelatedItemGroupDto(
            String code,
            String label,
            int count,
            String href
    ) {
    }

    @Builder
    public record ActionStateDto(
            boolean canRunChecks,
            boolean canPublish,
            boolean canSchedulePublication,
            boolean canRunRollbackTest,
            boolean canSendReminders,
            boolean published,
            int remainingActionCount,
            String primaryActionLabel,
            String idempotencyKey,
            List<String> disabledReasons,
            List<DisabledActionDto> disabledActionItems
    ) {
    }
}
