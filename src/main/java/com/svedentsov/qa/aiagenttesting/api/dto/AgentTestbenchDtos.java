package com.svedentsov.qa.aiagenttesting.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AgentTestbenchDtos {

    private AgentTestbenchDtos() {
    }

    public record AgentCatalogGroupDto(
            String level,
            String title,
            int count,
            List<AgentCatalogItemDto> agents
    ) {
    }

    public record AgentCatalogItemDto(
            String name,
            String title,
            String level,
            String category,
            String status,
            boolean active
    ) {
    }

    public record ScenarioPackageDto(
            UUID id,
            String code,
            String title,
            String version,
            String description,
            String status
    ) {
    }

    public record ScenarioDto(
            UUID id,
            UUID packageId,
            String agentName,
            String code,
            String title,
            String description,
            String status
    ) {
    }

    public record ScenarioVersionDto(
            UUID id,
            UUID scenarioId,
            String version,
            boolean active,
            Map<String, Object> inputPayload,
            Map<String, Object> expectedBehavior,
            Map<String, Object> policyConstraints,
            Map<String, Object> qualityProfile,
            Map<String, Object> modelConfig
    ) {
    }

    public record RunCreateRequest(
            String agentName,
            UUID scenarioVersionId,
            Map<String, Object> inputPayloadOverride,
            Map<String, Object> modelConfig
    ) {
    }

    public record RunSetCreateRequest(
            String agentName,
            UUID packageId,
            Map<String, Object> modelConfig
    ) {
    }

    public record RunSetResponse(
            UUID runSetId,
            int totalRuns,
            List<TestbenchRunDto> runs
    ) {
    }

    public record TestbenchRunDto(
            UUID runId,
            String agentName,
            UUID scenarioVersionId,
            UUID scenarioId,
            UUID runSetId,
            String status,
            String verdict,
            Integer progress,
            String currentStage,
            Map<String, Object> inputPayload,
            String renderedPrompt,
            String rawModelOutput,
            Map<String, Object> parsedOutput,
            List<TraceEventDto> trace,
            Map<String, Object> metrics,
            List<QualityCheckDto> qualityChecks,
            List<ArtifactDto> artifacts,
            BaselineDto baseline,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            String errorMessage
    ) {
    }

    public record CaseResultDto(
            UUID id,
            UUID runId,
            String caseKey,
            String title,
            String status,
            Double score,
            Double latencyMs,
            Double costUsd,
            Map<String, Object> requestPayload,
            Map<String, Object> responsePayload,
            Map<String, Object> metadata,
            int sortOrder,
            OffsetDateTime createdAt
    ) {
    }

    public record QualityCheckDto(
            String code,
            String title,
            String status,
            boolean blocking,
            String summary,
            Map<String, Object> details,
            int sortOrder
    ) {
    }

    public record TraceEventDto(
            String stage,
            String status,
            Integer progress,
            String message,
            OffsetDateTime timestamp
    ) {
    }

    public record ArtifactDto(
            UUID id,
            String artifactType,
            String title,
            String internalUri,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {
    }

    public record BaselineDto(
            UUID id,
            String agentName,
            UUID scenarioId,
            UUID scenarioVersionId,
            UUID runId,
            String baselineVersion,
            String status,
            String approvedBy,
            OffsetDateTime approvedAt
    ) {
    }

    public record BaselineApproveRequest(
            UUID runId
    ) {
    }

    public record CompareRunsRequest(
            UUID leftRunId,
            UUID rightRunId
    ) {
    }

    public record CompareRunsResponse(
            UUID leftRunId,
            UUID rightRunId,
            Map<String, Object> differences
    ) {
    }

    public record ProgressEventDto(
            UUID runId,
            UUID scenarioVersionId,
            String status,
            String stage,
            Integer progress,
            String message,
            OffsetDateTime timestamp
    ) {
    }
}
