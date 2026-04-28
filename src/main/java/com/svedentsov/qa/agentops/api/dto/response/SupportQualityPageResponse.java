package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SupportQualityPageResponse(
        HeaderMetaDto headerMeta,
        List<ScenarioPackageDto> scenarioPackages,
        String activePackageCode,
        List<MetricTableRowDto> metrics,
        RunPreviewDto runPreview,
        ContributionBreakdownDto contributionBreakdown,
        List<RecommendationResponse> recommendations
) {

    @Builder
    public record HeaderMetaDto(
            UUID modelVersionId,
            UUID projectId,
            String environment,
            OffsetDateTime generatedAt,
            String dataFreshness
    ) {
    }

    @Builder
    public record ScenarioPackageDto(
            UUID id,
            String code,
            String name,
            String description,
            String icon,
            String color,
            int scenarioCount,
            boolean active
    ) {
    }

    @Builder
    public record MetricTableRowDto(
            int index,
            UUID metricId,
            String metricCode,
            String metricName,
            String description,
            String formula,
            String signalSource,
            String groupCode,
            String groupName,
            BigDecimal weightPercent,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            BigDecimal contribution,
            String status,
            boolean hardGate
    ) {
    }

    @Builder
    public record RunPreviewDto(
            UUID runId,
            UUID scorecardId,
            String status,
            String scenarioPackage,
            String scenarioName,
            String language,
            String modelName,
            String agentName,
            String agentLevel,
            BigDecimal temperature,
            OffsetDateTime date,
            BigDecimal score,
            String verdict,
            String recommendation,
            EscalationResultDto escalation,
            String dialogUrl,
            String logUrl
    ) {
    }

    @Builder
    public record EscalationResultDto(
            boolean escalationRequired,
            boolean escalated,
            boolean resolvedByAgent,
            String escalationRule,
            String riskLevel
    ) {
    }

    @Builder
    public record ContributionBreakdownDto(
            BigDecimal total,
            List<ContributionItemDto> positive,
            List<ContributionItemDto> negative,
            List<ContributionItemDto> all
    ) {
    }

    @Builder
    public record ContributionItemDto(
            String metricCode,
            String metricName,
            BigDecimal contribution,
            BigDecimal delta,
            String groupCode,
            String status
    ) {
    }

    @Builder
    public record DialogPayloadDto(
            UUID runId,
            String dialogRef,
            List<Map<String, Object>> messages
    ) {
    }

    @Builder
    public record LogPayloadDto(
            UUID runId,
            String logRef,
            List<Map<String, Object>> events
    ) {
    }
}
