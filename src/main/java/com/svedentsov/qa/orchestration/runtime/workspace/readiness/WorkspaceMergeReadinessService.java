package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Открытая граница ORCH-405; не выполняет и не включает слияние. */
@Service
public final class WorkspaceMergeReadinessService {
    private final WorkspaceMergeReadinessRepository repository;

    public WorkspaceMergeReadinessService(WorkspaceMergeReadinessRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public Mono<MergeReadinessDecision> assess(AssessMergeReadinessCommand command) {
        return repository.assess(Objects.requireNonNull(command, "command"));
    }

    public Mono<MergeReadinessDecision> findById(UUID decisionId) {
        return repository.findById(decisionId);
    }

    public Mono<MergeReadinessDecision> findLatest(UUID workspaceId, UUID runId) {
        return repository.findLatest(workspaceId, runId);
    }
}
