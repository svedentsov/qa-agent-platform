package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record CitationAuditResponse(
        HeaderDto header,
        FilterOptionsDto filters,
        List<ScenarioTabDto> scenarioTabs,
        List<KpiDto> kpis,
        ClaimTableDto claimTable,
        SelectedClaimDto selectedClaim,
        ScoreSummaryDto scoreSummary,
        PageMetaDto pageMeta
) {

    @Builder
    public record HeaderDto(
            String title,
            String subtitle,
            String periodLabel,
            OffsetDateTime updatedAt,
            String dataFreshnessStatus,
            int totalAnswers,
            int totalClaims,
            String modelName,
            String environment
    ) {
    }

    @Builder
    public record FilterOptionsDto(
            List<FilterOptionDto> answerOptions,
            List<FilterOptionDto> statusOptions,
            List<FilterOptionDto> reviewerOptions,
            List<FilterOptionDto> environmentOptions,
            List<FilterOptionDto> modelOptions,
            SelectedFiltersDto selected
    ) {
    }

    @Builder
    public record FilterOptionDto(
            String value,
            String label,
            int count
    ) {
    }

    @Builder
    public record SelectedFiltersDto(
            UUID projectId,
            String agentName,
            UUID modelVersionId,
            String environment,
            String scenarioPackageCode,
            String status,
            String reviewerId,
            Instant start,
            Instant end,
            String query,
            int offset,
            int limit,
            String sort
    ) {
    }

    @Builder
    public record ScenarioTabDto(
            String code,
            String label,
            int answerCount,
            int claimCount,
            String status,
            boolean active,
            String iconKey
    ) {
    }

    @Builder
    public record KpiDto(
            String code,
            String label,
            Double value,
            String unit,
            Double delta,
            String deltaLabel,
            String direction,
            String quality,
            String tooltip
    ) {
    }

    @Builder
    public record ClaimTableDto(
            List<TableColumnDto> columns,
            List<ClaimRowDto> rows,
            PaginationDto pagination,
            List<LegendItemDto> legend
    ) {
    }

    @Builder
    public record TableColumnDto(
            String key,
            String label,
            String width
    ) {
    }

    @Builder
    public record ClaimRowDto(
            int index,
            UUID linkId,
            UUID runId,
            String claimText,
            String sourceDocument,
            String sourceType,
            String sourcePage,
            String citationSpan,
            Double citationCoverage,
            String supportStrength,
            String conflictRisk,
            String freshnessLabel,
            Integer freshnessDays,
            String reviewerDecision,
            String decisionReason,
            Double confidencePercent,
            Double hallucinationRiskPercent,
            String riskLevel,
            String suggestedAction,
            boolean selected,
            String tone
    ) {
    }

    @Builder
    public record PaginationDto(
            int offset,
            int limit,
            int returned,
            int total,
            boolean hasMore
    ) {
    }

    @Builder
    public record LegendItemDto(
            String code,
            String label,
            String tone
    ) {
    }

    @Builder
    public record SelectedClaimDto(
            String positionLabel,
            ClaimRowDto claim,
            String answerFragment,
            CitationFragmentDto primaryCitation,
            List<CitationFragmentDto> additionalSources,
            List<RelatedDocumentDto> relatedDocuments,
            List<UnsupportedPartDto> unsupportedParts,
            QualityImpactDto qualityImpact,
            ReviewerDto reviewer,
            ClaimAssessmentDto assessment,
            List<ReviewerQuickActionDto> quickActions,
            List<CitationFragmentDto> conflictSources
    ) {
    }

    @Builder
    public record CitationFragmentDto(
            String documentTitle,
            String documentType,
            String page,
            String section,
            String text,
            Double coveragePercent,
            String sourceRole,
            String sourceUri,
            String documentDate,
            SourceDiagnosticDto diagnostics,
            List<String> highlightTerms,
            boolean primary
    ) {
    }

    @Builder
    public record RelatedDocumentDto(
            String title,
            String documentType,
            String page,
            String date,
            Double relevance,
            String authorityLevel,
            String version,
            String conflictRisk,
            String sourceUri
    ) {
    }

    @Builder
    public record UnsupportedPartDto(
            String text,
            String reason,
            String severity,
            String suggestedAction
    ) {
    }

    @Builder
    public record QualityImpactDto(
            Double coverageContribution,
            Double supportContribution,
            Double conflictContribution,
            Double freshnessContribution,
            Double totalContribution
    ) {
    }

    @Builder
    public record ClaimAssessmentDto(
            String decisionCode,
            String decisionLabel,
            Double confidencePercent,
            Double hallucinationRiskPercent,
            String riskLevel,
            String coverageReason,
            String supportReason,
            String conflictReason,
            String freshnessReason,
            String suggestedAction,
            String gateStatus
    ) {
    }

    @Builder
    public record SourceDiagnosticDto(
            String sourcePath,
            String authorityLevel,
            String version,
            String freshnessStatus,
            String conflictReason
    ) {
    }

    @Builder
    public record ReviewerQuickActionDto(
            String code,
            String label,
            String relationStatus,
            Boolean verified,
            String reasonTemplate
    ) {
    }

    @Builder
    public record ReviewerDto(
            String decision,
            String reviewerId,
            String reviewerName,
            OffsetDateTime reviewedAt,
            String note,
            String reason,
            List<ReviewerHistoryDto> history
    ) {
    }

    @Builder
    public record ReviewerHistoryDto(
            String decision,
            String reviewerId,
            OffsetDateTime reviewedAt,
            String note,
            String reason
    ) {
    }

    @Builder
    public record ScoreSummaryDto(
            Double score,
            String label,
            String quality,
            Double maxScore,
            String qualityGateStatus,
            String qualityGateReason,
            List<ScoreContributionDto> contributions
    ) {
    }

    @Builder
    public record ScoreContributionDto(
            String code,
            String label,
            Double value,
            String unit,
            String tone
    ) {
    }

    @Builder
    public record PageMetaDto(
            OffsetDateTime generatedAt,
            UUID selectedClaimId,
            int supportedCount,
            int partialCount,
            int unsupportedCount,
            int contradictedCount,
            int unverifiedCount,
            int problemCount,
            int waitingReviewCount,
            int staleSourceCount,
            List<String> warnings,
            List<ProblemBucketDto> topProblemSources,
            Map<String, Object> debug
    ) {
    }

    @Builder
    public record ProblemBucketDto(
            String code,
            String label,
            int count,
            String tone
    ) {
    }
}
