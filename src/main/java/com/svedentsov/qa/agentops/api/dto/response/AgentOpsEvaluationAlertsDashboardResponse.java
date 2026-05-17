package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentOpsEvaluationAlertsDashboardResponse(
        OffsetDateTime generatedAt,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        String periodLabel,
        boolean live,
        int refreshIntervalSeconds,
        List<KpiDto> kpis,
        List<ActiveAlertDto> activeAlerts,
        EscalationRouteDto escalationRoute,
        List<IncidentDto> recentIncidents,
        List<AutoCloseRuleDto> autoCloseRules,
        DeduplicationPolicyDto deduplication,
        List<TrendBucketDto> trend,
        List<DomainDistributionDto> domainDistribution,
        List<AcknowledgementDto> recentAcknowledgements,
        OperationalMetricsDto operationalMetrics,
        FiltersDto filters,
        PageMetaDto pageMeta
) {

    @Builder
    public record KpiDto(
            String key,
            String label,
            long value,
            Double deltaPercent,
            String deltaDirection,
            String deltaLabel,
            String tone
    ) {
    }

    @Builder
    public record ActiveAlertDto(
            UUID id,
            String alertType,
            String severity,
            UUID scorecardId,
            UUID runId,
            String sourceCode,
            String dedupeKey,
            String metricCode,
            String metricName,
            String thresholdLabel,
            Double observedValue,
            Double thresholdValue,
            String domainCode,
            String domainName,
            String agentName,
            String agentLevel,
            String environment,
            String scenarioPackageCode,
            String scenarioPackageName,
            String escalationStage,
            String escalationStepTitle,
            String responsible,
            String status,
            boolean confirmationRequired,
            boolean hardGate,
            String slaRisk,
            Integer repeatCount,
            long ageSeconds,
            OffsetDateTime triggeredAt,
            OffsetDateTime nextEscalationAt,
            OffsetDateTime lastObservedAt,
            String inspectorPath,
            String lineagePath,
            String title,
            String message,
            Map<String, Object> details
    ) {
    }

    @Builder
    public record EscalationRouteDto(
            UUID chainId,
            String chainName,
            List<EscalationRouteStepDto> steps
    ) {
    }

    @Builder
    public record EscalationRouteStepDto(
            int level,
            String stage,
            String title,
            String targetType,
            String target,
            int waitMinutes,
            long queuedAlerts,
            String state
    ) {
    }

    @Builder
    public record IncidentDto(
            String code,
            UUID alertId,
            String severity,
            String status,
            String title,
            String summary,
            String agentName,
            long ageSeconds,
            OffsetDateTime openedAt
    ) {
    }

    @Builder
    public record AutoCloseRuleDto(
            String code,
            String title,
            String description,
            boolean enabled
    ) {
    }

    @Builder
    public record DeduplicationPolicyDto(
            String keyPattern,
            String window,
            int similarityThresholdPercent,
            String action
    ) {
    }

    @Builder
    public record TrendBucketDto(
            OffsetDateTime bucketStart,
            String label,
            long info,
            long warning,
            long critical,
            long hardGate,
            long total
    ) {
    }

    @Builder
    public record DomainDistributionDto(
            String domainCode,
            String domainName,
            String color,
            long count,
            double percent
    ) {
    }

    @Builder
    public record AcknowledgementDto(
            UUID alertId,
            String actor,
            String agentName,
            String metricName,
            String title,
            long ageSeconds,
            OffsetDateTime acknowledgedAt
    ) {
    }

    @Builder
    public record OperationalMetricsDto(
            Long mttaSeconds,
            Long mttrSeconds,
            Double repeatRatePercent,
            Double autoCloseRatioPercent,
            long totalObservations,
            List<TopDimensionDto> topNoisyAgents,
            List<TopDimensionDto> topNoisyDomains,
            List<TopDimensionDto> topNoisyMetrics
    ) {
    }

    @Builder
    public record TopDimensionDto(
            String code,
            String label,
            long count,
            double percent
    ) {
    }

    @Builder
    public record FiltersDto(
            List<FacetDto> severities,
            List<FacetDto> statuses,
            List<FacetDto> domains,
            List<FacetDto> agents,
            List<FacetDto> environments,
            List<FacetDto> scenarioPackages,
            List<FacetDto> escalationStages,
            List<FacetDto> responsibles
    ) {
    }

    @Builder
    public record FacetDto(
            String value,
            String label,
            long count
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int total,
            boolean hasMore
    ) {
    }
}
