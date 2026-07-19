package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Trajectory-storage adapter for the neutral completed-run evidence query. */
@Component
public class AgentRuntimeCompletedRunEvidenceAdapter implements CompletedRunEvidenceQueryPort {

    private static final Set<String> NON_TERMINAL_STATUSES = Set.of(
            "QUEUED", "PENDING", "STARTED", "RUNNING", "IN_PROGRESS"
    );

    private final AgentRuntimeTrajectoryRepository repository;
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final ObjectMapper objectMapper;

    public AgentRuntimeCompletedRunEvidenceAdapter(
            AgentRuntimeTrajectoryRepository repository,
            AgentRuntimeTrajectoryService trajectoryService,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.trajectoryService = trajectoryService;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<CompletedRunEvidence> findById(UUID trajectoryId) {
        if (trajectoryId == null) {
            return Mono.empty();
        }
        return repository.findById(trajectoryId)
                .filter(this::isCompleted)
                .map(this::map);
    }

    @Override
    public Flux<CompletedRunEvidence> search(CompletedRunEvidenceQueryPort.Search search) {
        CompletedRunEvidenceQueryPort.Search safe = search == null
                ? new CompletedRunEvidenceQueryPort.Search(null, null, "", 200)
                : search;
        return repository.findAll()
                .filter(this::isCompleted)
                .filter(trajectory -> insideWindow(trajectory.getCreatedAt(), safe.createdFrom(), safe.createdTo()))
                .filter(trajectory -> safe.interactionMode().isBlank()
                        || safe.interactionMode().equalsIgnoreCase(text(trajectory.getInteractionMode())))
                .sort(Comparator.comparing(
                        AgentRuntimeTrajectory::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .take(safe.limit())
                .map(this::map);
    }

    private CompletedRunEvidence map(AgentRuntimeTrajectory trajectory) {
        return new CompletedRunEvidence(
                trajectory.getId(),
                trajectory.getTaskId(),
                trajectory.getSessionId(),
                trajectory.getInteractionMode(),
                trajectory.getStatus(),
                trajectory.getEventCount(),
                trajectory.getFinalEvent(),
                trajectory.isContainsError(),
                trajectory.getUserContentHash(),
                trajectory.getAssistantContentHash(),
                trajectory.getCreatedAt(),
                trajectoryService.parseTrace(trajectory),
                trajectory.getExecutionProvenance(),
                trajectory.getIntegrityStatus(),
                trajectory.getIntegrityHash(),
                Boolean.TRUE.equals(trajectory.getExcludedFromLearning()),
                AgentRuntimeTrajectoryIntegrity.validHash(trajectory, objectMapper),
                trajectory.getUserMessageId(),
                trajectory.getAssistantMessageId(),
                trajectoryService.parseEvalSummary(trajectory)
        );
    }

    private boolean isCompleted(AgentRuntimeTrajectory trajectory) {
        String status = trajectory == null ? "" : text(trajectory.getStatus()).toUpperCase(Locale.ROOT);
        return !status.isBlank() && !NON_TERMINAL_STATUSES.contains(status);
    }

    private boolean insideWindow(Instant createdAt, Instant from, Instant to) {
        return createdAt != null
                && (from == null || !createdAt.isBefore(from))
                && (to == null || !createdAt.isAfter(to));
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }
}
