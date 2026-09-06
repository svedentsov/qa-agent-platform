package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.DiagnosticSummary;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.UUID;

/** Bounded metadata projection, including diagnostic manifests that have no operational run yet. */
public interface PushEvaluatorDiagnosticHistoryPort {
    Flux<DiagnosticSummary> list(Query query);
    record Query(UUID projectId, String evaluatorCode, Integer version, UUID versionId, String status, UUID runId,
        Instant from, Instant to, Instant cursorTime, UUID cursorRunId, int limit) { }
}
