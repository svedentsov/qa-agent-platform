package com.svedentsov.qa.aiagenttesting.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AiAgentTestingScenarioDetailDtos {

    private AiAgentTestingScenarioDetailDtos() {
    }

    public record ScenarioDetailDto(
            ScenarioHeaderDto header,
            ScenarioMetaStripDto meta,
            ScenarioPayloadDto payload,
            ScenarioExpectedResultDto expectedResult,
            ScenarioDescriptionDto description,
            List<ScoreTrendPointDto> scoreTrend,
            ScenarioLatestRunDto latestRun,
            List<ScenarioAssertionDto> failedAssertions,
            ScenarioApprovalChecklistDto approvalChecklist,
            List<ScenarioArtifactDto> artifacts,
            List<ScenarioArtifactPreviewDto> artifactPreviews,
            ScenarioLiveRunDto liveRun,
            List<ScenarioVersionHistoryDto> versions,
            ScenarioVersionDiffDto versionDiff,
            ScenarioReviewReadinessDto reviewReadiness,
            List<ScenarioActionDto> actions,
            List<String> tags,
            ScenarioAdditionalInfoDto additional,
            OffsetDateTime generatedAt
    ) {
    }

    public record ScenarioHeaderDto(
            UUID scenarioId,
            String code,
            String title,
            String status,
            String statusLabel,
            String ownerName,
            String ownerRole,
            String version,
            String agentName,
            String agentTitle,
            String agentVersion,
            String promptVersion,
            String model,
            Double temperature
    ) {
    }

    public record ScenarioMetaStripDto(
            DatasetDto dataset,
            KnowledgeSourceDto knowledgeSource,
            BaselineDto baseline
    ) {
    }

    public record DatasetDto(
            String title,
            Integer recordCount
    ) {
    }

    public record KnowledgeSourceDto(
            String title,
            String version,
            OffsetDateTime updatedAt
    ) {
    }

    public record BaselineDto(
            UUID runId,
            String version,
            OffsetDateTime date,
            String metricName,
            Double score
    ) {
    }

    public record ScenarioPayloadDto(
            Map<String, Object> value,
            String format,
            boolean empty
    ) {
    }

    public record ScenarioExpectedResultDto(
            Map<String, Object> schema,
            String schemaUri,
            String schemaLabel,
            List<SchemaStatDto> stats,
            List<String> successCriteria,
            List<String> negativeCases,
            List<String> boundaryCases,
            List<String> traceabilityRequirements,
            List<SchemaValidationIssueDto> validationIssues
    ) {
    }

    public record SchemaStatDto(
            String label,
            int value
    ) {
    }

    public record SchemaValidationIssueDto(
            String code,
            String severity,
            String message
    ) {
    }

    public record ScenarioDescriptionDto(
            String text
    ) {
    }

    public record ScoreTrendPointDto(
            OffsetDateTime timestamp,
            String label,
            Double score,
            Double threshold,
            UUID runId,
            String status
    ) {
    }

    public record ScenarioLatestRunDto(
            UUID runId,
            String status,
            String statusLabel,
            OffsetDateTime startedAt,
            Long durationMs,
            String environment,
            String initiatedBy,
            String agentVersion,
            String promptVersion,
            String model,
            Double score,
            Double threshold,
            String reviewStatus
    ) {
    }

    public record ScenarioLiveRunDto(
            UUID runId,
            String status,
            String statusLabel,
            Integer progress,
            String currentStage,
            boolean running,
            List<RunStageDto> stages,
            List<RunLogDto> logs,
            ScenarioRunScorecardDto scorecard,
            List<ScenarioAssertionDto> failedAssertions,
            List<ScenarioArtifactDto> artifacts
    ) {
    }

    public record RunStageDto(
            String code,
            String label,
            String status,
            Integer progress,
            String message,
            OffsetDateTime timestamp
    ) {
    }

    public record RunLogDto(
            String level,
            String source,
            String message,
            OffsetDateTime timestamp
    ) {
    }

    public record ScenarioRunScorecardDto(
            Double totalScore,
            String verdict,
            String verdictLabel,
            List<ScenarioScoreCriterionDto> criteria
    ) {
    }

    public record ScenarioScoreCriterionDto(
            String code,
            String label,
            Double score,
            Double weight,
            String status,
            String explanation
    ) {
    }

    public record ScenarioAssertionDto(
            String code,
            String title,
            String message,
            String severity,
            boolean blocking,
            String source
    ) {
    }

    public record ScenarioApprovalChecklistDto(
            int completed,
            int total,
            int progressPercent,
            List<ApprovalChecklistItemDto> items,
            boolean canApprove
    ) {
    }

    public record ApprovalChecklistItemDto(
            String code,
            String label,
            boolean checked,
            boolean required,
            String checkedBy,
            OffsetDateTime checkedAt
    ) {
    }

    public record ScenarioArtifactDto(
            UUID id,
            String artifactType,
            String title,
            String internalUri,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {
    }

    public record ScenarioArtifactPreviewDto(
            String id,
            String title,
            String artifactType,
            String previewKind,
            Map<String, Object> payload,
            List<String> lines,
            OffsetDateTime createdAt
    ) {
    }

    public record ScenarioVersionHistoryDto(
            UUID versionId,
            String version,
            boolean active,
            String promptVersion,
            String model,
            Double temperature,
            String payloadFingerprint,
            String expectedFingerprint,
            int criteriaCount
    ) {
    }

    public record ScenarioVersionDiffDto(
            String leftVersion,
            String rightVersion,
            List<ScenarioVersionDiffItemDto> items
    ) {
    }

    public record ScenarioVersionDiffItemDto(
            String section,
            String label,
            String changeType,
            String leftValue,
            String rightValue,
            String impact
    ) {
    }

    public record ScenarioReviewReadinessDto(
            String status,
            int blockerCount,
            int warningCount,
            List<ScenarioReviewCheckDto> checks,
            List<String> recommendations
    ) {
    }

    public record ScenarioReviewCheckDto(
            String code,
            String label,
            String status,
            String severity,
            String message
    ) {
    }

    public record ScenarioActionDto(
            String code,
            String label,
            String tone,
            boolean enabled,
            String path
    ) {
    }

    public record ScenarioAdditionalInfoDto(
            String packageTitle,
            String environment,
            String priority,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    public record ScenarioApprovalChecklistUpdateRequest(
            Boolean checked
    ) {
    }

    public record ScenarioRunLaunchResponse(
            UUID runId,
            UUID scenarioId,
            String status,
            Integer progress,
            String runDetailPath
    ) {
    }
}
