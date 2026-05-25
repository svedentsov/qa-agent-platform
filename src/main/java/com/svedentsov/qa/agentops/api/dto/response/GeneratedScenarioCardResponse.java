package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record GeneratedScenarioCardResponse(
        UUID id,
        UUID generationRunId,
        UUID packageScenarioId,
        String agentId,
        String agentName,
        String agentLevel,
        String title,
        String description,
        String scenarioType,
        String priority,
        String lifecycleStatus,
        BigDecimal confidenceScore,
        String confidenceLabel,
        BigDecimal duplicateScore,
        int duplicateCount,
        BigDecimal coverageDeltaPercent,
        BigDecimal estimatedCostUsd,
        BigDecimal estimatedDurationSeconds,
        boolean requiresHumanApproval,
        String manualApprovalStatus,
        Map<String, Object> inputPayload,
        Map<String, Object> expectedOutcome,
        List<MetricDto> checkedMetrics,
        List<CriterionDto> passCriteria,
        int negativeVariantsCount,
        int edgeCasesCount,
        List<String> tags,
        List<String> riskTags,
        List<SourceRefDto> sourceRefs,
        List<SimilarityDto> similarities,
        ReviewDto review,
        GenerationTraceDto generationTrace,
        BigDecimal sortScore,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    @Builder
    public record MetricDto(
            String code,
            String label,
            String description
    ) {
    }

    @Builder
    public record CriterionDto(
            String label,
            BigDecimal threshold,
            Boolean required,
            String unit
    ) {
    }

    @Builder
    public record SourceRefDto(
            String type,
            String id,
            String label
    ) {
    }

    @Builder
    public record SimilarityDto(
            UUID scenarioId,
            UUID packageScenarioId,
            BigDecimal score,
            String reason
    ) {
    }

    @Builder
    public record ReviewDto(
            BigDecimal qualityScore,
            String qualityStatus,
            List<String> warnings,
            List<String> blockingIssues,
            List<String> recommendations,
            boolean readyToPublish,
            List<ReviewEventDto> history
    ) {
    }

    @Builder
    public record ReviewEventDto(
            String status,
            String manualApprovalStatus,
            String comment,
            String reviewerId,
            String reviewedAt
    ) {
    }

    @Builder
    public record GenerationTraceDto(
            String promptTemplateVersion,
            String generationConfigVersion,
            String feedback,
            String qualityGateMode,
            List<String> evidenceLabels
    ) {
    }
}
