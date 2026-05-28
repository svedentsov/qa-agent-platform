package com.svedentsov.qa.aiagenttesting.api.dto.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AiAgentTestingRunDtos {

    private AiAgentTestingRunDtos() {
    }

    public record RunDetailDto(
            RunIdentityDto run,
            ScenarioIdentityDto scenario,
            AgentIdentityDto agent,
            RunInputDto input,
            PromptSnapshotDto prompt,
            RunOutputDto output,
            RunMetricsDto metrics,
            RunScorecardDto scorecard,
            RunRiskDto risk,
            List<QualityCheckDetailDto> qualityChecks,
            List<TraceEventDetailDto> trace,
            List<ArtifactSummaryDto> artifacts,
            BaselineSummaryDto baseline,
            RecommendationDto recommendation,
            OffsetDateTime generatedAt
    ) {
    }

    public record RunIdentityDto(
            UUID id,
            UUID runSetId,
            String status,
            String verdict,
            Integer progress,
            String currentStage,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long durationMs,
            String errorMessage
    ) {
    }

    public record ScenarioIdentityDto(
            UUID id,
            UUID versionId,
            String version,
            String code,
            String title,
            String packageTitle
    ) {
    }

    public record AgentIdentityDto(
            String name,
            String title,
            String description,
            String level,
            String category,
            String categoryLabel
    ) {
    }

    public record RunInputDto(
            Map<String, Object> payload,
            Map<String, Object> expectedBehavior,
            Map<String, Object> policyConstraints,
            Map<String, Object> modelConfig
    ) {
    }

    public record PromptSnapshotDto(
            String renderedPrompt,
            boolean available
    ) {
    }

    public record RunOutputDto(
            String rawModelOutput,
            Map<String, Object> parsedOutput,
            int parsedItemCount,
            boolean empty
    ) {
    }

    public record RunMetricsDto(
            Long durationMs,
            Double durationSeconds,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens,
            Double estimatedCostUsd,
            Integer checksPassed,
            Integer checksFailed,
            Integer checksWarning,
            Integer blockingFailures,
            Integer traceEvents
    ) {
    }

    public record RunScorecardDto(
            Double totalScore,
            String verdict,
            String verdictLabel,
            String source,
            boolean weightsVisibleByDefault,
            List<ScoreCriterionDto> criteria
    ) {
    }

    public record ScoreCriterionDto(
            String code,
            String label,
            Double score,
            Double weight,
            Double contribution,
            String status,
            String explanation
    ) {
    }

    public record RunRiskDto(
            String level,
            Double score,
            List<RiskDistributionDto> distribution,
            List<RiskFactorDto> factors,
            int majorIssues,
            int minorIssues
    ) {
    }

    public record RiskDistributionDto(
            String level,
            String label,
            int count,
            double percent
    ) {
    }

    public record RiskFactorDto(
            String code,
            String title,
            String severity,
            String explanation
    ) {
    }

    public record QualityCheckDetailDto(
            String code,
            String title,
            String status,
            boolean blocking,
            String summary,
            Map<String, Object> details,
            int sortOrder
    ) {
    }

    public record TraceEventDetailDto(
            String stage,
            String status,
            Integer progress,
            String message,
            OffsetDateTime timestamp
    ) {
    }

    public record ArtifactSummaryDto(
            UUID id,
            String artifactType,
            String title,
            String internalUri,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {
    }

    public record BaselineSummaryDto(
            UUID id,
            UUID runId,
            String baselineVersion,
            String status,
            String approvedBy,
            OffsetDateTime approvedAt
    ) {
    }

    public record RecommendationDto(
            String tone,
            String title,
            String message
    ) {
    }

    public record RunCompareDto(
            RunComparisonSideDto left,
            RunComparisonSideDto right,
            List<RunComparisonDeltaDto> deltas,
            ComparisonSummaryDto summary,
            OffsetDateTime generatedAt
    ) {
    }

    public record RunComparisonSideDto(
            UUID runId,
            String title,
            String agentName,
            String status,
            String verdict,
            Double totalScore,
            String riskLevel,
            Long durationMs,
            Integer totalTokens,
            Double estimatedCostUsd
    ) {
    }

    public record RunComparisonDeltaDto(
            String group,
            String label,
            String leftValue,
            String rightValue,
            String direction,
            String severity,
            String explanation
    ) {
    }

    public record ComparisonSummaryDto(
            String verdict,
            String title,
            String message,
            int improved,
            int degraded,
            int unchanged
    ) {
    }

    public record ScenarioCatalogDto(
            List<ScenarioPackageSummaryDto> packages,
            OffsetDateTime generatedAt
    ) {
    }

    public record ScenarioPackageSummaryDto(
            UUID id,
            String code,
            String title,
            String version,
            String description,
            String status,
            List<ScenarioSummaryDto> scenarios
    ) {
    }

    public record ScenarioSummaryDto(
            UUID id,
            String code,
            String title,
            String agentName,
            UUID activeVersionId,
            String activeVersion,
            UUID lastRunId,
            String lastVerdict,
            String lastRiskLevel,
            UUID baselineRunId,
            long runCount,
            Double successRate,
            boolean hasOracle
    ) {
    }
}
