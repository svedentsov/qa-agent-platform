package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBuilderRunDiagnosticsResponse(
        UUID runId,
        QualityGateDto qualityGate,
        RuntimeCompletenessDto completeness,
        List<DiagnosticIssueDto> issues,
        List<ScenarioBuilderPipelineStepResponse> expectedSteps,
        List<ScenarioBuilderPipelineStepResponse> actualSteps,
        List<RuntimeEventDto> events
) {
    @Builder
    public record QualityGateDto(
            String status,
            int completedRequirements,
            int totalRequirements,
            int missingRequirements,
            List<String> missingEventTypes,
            String message
    ) {
    }

    @Builder
    public record RuntimeCompletenessDto(
            int traceEventCount,
            int knownEventCount,
            int unknownEventCount,
            int persistedStepCount,
            int failedStepCount,
            int skippedStepCount,
            int runScenarioCount,
            int evidenceLinkCount,
            BigDecimal traceCompletenessPercent,
            BigDecimal evidenceCoveragePercent
    ) {
    }

    @Builder
    public record DiagnosticIssueDto(
            String code,
            String severity,
            String priority,
            String owner,
            String message,
            String action,
            String relatedObject,
            String actionCode,
            String actionUrl
    ) {
    }

    @Builder
    public record RuntimeEventDto(
            String eventType,
            String canonicalEventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            Long offsetMs,
            Long durationMs
    ) {
    }
}
