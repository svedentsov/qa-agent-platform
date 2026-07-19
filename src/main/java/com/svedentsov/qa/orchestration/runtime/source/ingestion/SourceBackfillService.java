package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class SourceBackfillService {

    private final SourceIngestionRepository repository;
    private final OrchestrationTimeSource timeSource;

    public SourceBackfillService(SourceIngestionRepository repository) {
        this(repository, new SystemOrchestrationTimeSource());
    }

    @Autowired
    public SourceBackfillService(
            SourceIngestionRepository repository,
            OrchestrationTimeSource timeSource
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Transactional
    public Mono<SourceBackfillRun> start(String runKey, String checkpointJson) {
        return repository.startBackfill(
                requireNonBlank(runKey, "runKey"),
                normalizeCheckpoint(checkpointJson),
                timeSource.now()
        );
    }

    @Transactional
    public Mono<SourceBackfillRun> recordProgress(
            UUID runId,
            long expectedOptimisticVersion,
            SourceBackfillCounters delta,
            String checkpointJson
    ) {
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(delta, "delta");
        return repository.incrementBackfill(
                        runId,
                        expectedOptimisticVersion,
                        delta,
                        normalizeCheckpoint(checkpointJson),
                        timeSource.now()
                )
                .switchIfEmpty(backfillConflict(runId));
    }

    @Transactional
    public Mono<SourceBackfillRun> finish(
            UUID runId,
            long expectedOptimisticVersion,
            SourceBackfillStatus status,
            String errorCode,
            String errorMessage
    ) {
        Objects.requireNonNull(runId, "runId");
        SourceBackfillStatus terminalStatus = Objects.requireNonNull(status, "status");
        if (!terminalStatus.terminal()) {
            throw new IllegalArgumentException("status must be terminal");
        }
        return repository.finishBackfill(
                        runId,
                        expectedOptimisticVersion,
                        terminalStatus,
                        trimToNull(errorCode),
                        trimToNull(errorMessage),
                        timeSource.now()
                )
                .switchIfEmpty(backfillConflict(runId));
    }

    private static <T> Mono<T> backfillConflict(UUID runId) {
        return Mono.error(new SourceIngestionConflictException(
                "Backfill run is terminal or its CAS version is stale: " + runId
        ));
    }

    private static String normalizeCheckpoint(String checkpointJson) {
        return checkpointJson == null || checkpointJson.isBlank() ? "{}" : checkpointJson.trim();
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
