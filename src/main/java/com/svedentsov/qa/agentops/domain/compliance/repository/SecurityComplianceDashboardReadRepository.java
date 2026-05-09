package com.svedentsov.qa.agentops.domain.compliance.repository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface SecurityComplianceDashboardReadRepository {

    Flux<MetricResultRow> findMetricResults(
            String[] metricCodes,
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<ScorecardRow> findScorecards(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<SignalQualityCheckRow> findSignalQualityChecks(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<SignalQualityViolationRow> findSignalQualityViolations(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<RecommendationRow> findRecommendations(
            UUID projectId,
            String agentName,
            int limit
    );

    Flux<EvidenceRow> findEvidence(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentLevel,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<FrameworkRow> findFrameworks();

    Flux<ControlRow> findControls();

    Flux<ControlMappingRow> findControlMappings();

    Flux<ApplicabilityRow> findApplicability();

    record MetricResultRow(
            UUID metricResultId,
            UUID scorecardId,
            UUID runId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String metricCode,
            String metricName,
            String groupCode,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            String status,
            boolean hardGate,
            OffsetDateTime calculatedAt,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String verdict
    ) {
    }

    record ScorecardRow(
            UUID scorecardId,
            UUID runId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            BigDecimal totalScore,
            String verdict,
            OffsetDateTime calculatedAt,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd
    ) {
    }

    record SignalQualityCheckRow(
            UUID checkId,
            UUID runId,
            UUID scorecardId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String profileCode,
            String status,
            String metricCalculationStatus,
            Json severityCounts,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt
    ) {
    }

    record SignalQualityViolationRow(
            UUID violationId,
            UUID checkId,
            UUID runId,
            UUID scorecardId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String ruleCode,
            String ruleName,
            String signalCode,
            String severity,
            String action,
            String message,
            Json metricCodes,
            OffsetDateTime createdAt
    ) {
    }

    record RecommendationRow(
            UUID id,
            UUID projectId,
            String agentName,
            UUID metricId,
            String metricCode,
            UUID scorecardId,
            String priority,
            String title,
            String description,
            String status,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    record EvidenceRow(
            UUID id,
            UUID runId,
            UUID scorecardId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String environment,
            String artifactType,
            String name,
            String uri,
            String contentHash,
            String metricCode,
            String signalCode,
            Json metadata,
            OffsetDateTime createdAt
    ) {
    }

    record FrameworkRow(
            UUID id,
            String code,
            String name,
            String description,
            int sortOrder
    ) {
    }

    record ControlRow(
            UUID id,
            String code,
            String frameworkCode,
            String name,
            String description,
            String domain,
            String severity,
            String controlType,
            int sortOrder
    ) {
    }

    record ControlMappingRow(
            UUID id,
            String controlCode,
            String metricCode,
            String signalCode,
            String signalQualityRuleCode,
            BigDecimal weight
    ) {
    }

    record ApplicabilityRow(
            UUID id,
            String controlCode,
            String agentTypeCode,
            String agentTypeName,
            String applicability,
            int sortOrder
    ) {
    }
}
