package com.svedentsov.qa.agentops.domain.failurediagnostics.repository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface FailureDiagnosticsReadRepository {

    Mono<ScenarioDetailsRow> findScenarioForRun(UUID runId);

    Flux<RelatedFailureRow> findRelatedFailures(
            UUID currentRunId,
            UUID scenarioId,
            String metricCode,
            String assertionCode,
            int limit
    );

    record ScenarioDetailsRow(
            UUID runId,
            UUID packageId,
            UUID scenarioId,
            UUID runScenarioId,
            UUID modelVersionId,
            UUID projectId,
            String environment,
            String agentName,
            String agentLevel,
            String language,
            String modelName,
            BigDecimal temperature,
            String runStatus,
            BigDecimal runScore,
            String runVerdict,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            String createdBy,
            String packageCode,
            String packageName,
            String scenarioCode,
            String scenarioName,
            String scenarioDescription,
            Json inputPayload,
            Json expectedOutcome,
            Json riskTags,
            String scenarioStatus,
            BigDecimal scenarioScore,
            String scenarioVerdict,
            String riskLevel,
            Json scenarioMetadata
    ) {
    }

    record RelatedFailureRow(
            UUID runId,
            UUID scenarioId,
            String scenarioCode,
            String scenarioName,
            String status,
            String verdict,
            String riskLevel,
            OffsetDateTime date,
            String environment,
            String failureReason
    ) {
    }
}
