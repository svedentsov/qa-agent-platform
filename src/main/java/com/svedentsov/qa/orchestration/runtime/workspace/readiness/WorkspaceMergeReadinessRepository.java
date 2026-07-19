package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** Хранилище неизменяемых решений готовности. */
public interface WorkspaceMergeReadinessRepository {
    Mono<MergeReadinessDecision> assess(AssessMergeReadinessCommand command);

    Mono<MergeReadinessDecision> findById(UUID decisionId);

    Mono<MergeReadinessDecision> findLatest(UUID workspaceId, UUID runId);
}
