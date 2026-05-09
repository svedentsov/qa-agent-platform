package com.svedentsov.qa.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DraftGenerationDtos {

    private DraftGenerationDtos() {
    }

    public record DraftGenerationRunRequest(
            UUID projectId,
            List<UUID> requirementIds,
            String additionalContext,
            List<String> testTypes,
            Integer maxCount,
            String priority
    ) {
    }

    public record DraftGenerationRunResponse(
            UUID runId,
            String agentName,
            UUID projectId,
            String status,
            String verdict,
            Integer progress,
            String currentStage,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long durationMs,
            DraftGenerationResultDto result,
            String errorMessage
    ) {
    }

    public record DraftGenerationResultDto(
            String rawLlmResponse,
            Map<String, Object> extractedJson,
            List<DraftItemResultDto> draftItems,
            List<QualityCheckDto> qualityChecks,
            MetricsDto metrics,
            List<TraceabilityLinkResultDto> traceabilityLinks,
            List<UUID> testCaseIds,
            Map<String, Object> summary
    ) {
    }

    public record DraftItemResultDto(
            String id,
            UUID testCaseId,
            String title,
            String description,
            String type,
            String priority,
            List<UUID> sourceRequirementIds,
            List<String> tags
    ) {
    }

    public record QualityCheckDto(
            String code,
            String title,
            String status,
            boolean blocking,
            String details
    ) {
    }

    public record MetricsDto(
            Long inputTokens,
            Long outputTokens,
            Long totalTokens,
            Long durationMs,
            Double estimatedCostUsd,
            Integer generated,
            Integer filtered
    ) {
    }

    public record TraceabilityLinkResultDto(
            UUID requirementId,
            String requirementTitle,
            UUID testCaseId,
            String testCaseTitle,
            String linkType,
            Float confidence
    ) {
    }

    public record DraftGenerationProgressEvent(
            UUID runId,
            UUID projectId,
            String status,
            String stage,
            Integer progress,
            String message,
            OffsetDateTime timestamp
    ) {
    }

    public record DraftGenerationCompareRequest(
            UUID leftRunId,
            UUID rightRunId
    ) {
    }

    public record DraftGenerationCompareResponse(
            UUID leftRunId,
            UUID rightRunId,
            Map<String, Object> differences
    ) {
    }
}
