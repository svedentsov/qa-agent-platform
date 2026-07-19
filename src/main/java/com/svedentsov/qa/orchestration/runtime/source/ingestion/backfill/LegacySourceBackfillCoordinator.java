package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillCounters;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillRun;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillService;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Explicitly invoked backfill coordinator. It is neither a startup hook nor a background worker. */
@Service
@RequiredArgsConstructor
public class LegacySourceBackfillCoordinator {

    private static final String FAILED_RUN_CODE = "LEGACY_SOURCE_BACKFILL_ITEM_FAILED";

    private final LegacySourceBackfillPersistence persistence;
    private final LegacySourceBackfillItemService itemService;
    private final SourceBackfillService backfillService;
    private final ObjectMapper objectMapper;

    public Mono<SourceBackfillRun> run(String runKey) {
        String initialCheckpoint = checkpointJson(null, SourceBackfillCounters.none());
        return backfillService.start(runKey, initialCheckpoint)
                .flatMap(run -> {
                    validateCheckpointCounters(run);
                    return run.status().terminal() ? Mono.just(run) : continueRun(run);
                });
    }

    /**
     * Processes at most {@code batchSize} legacy files. If another row exists after the batch,
     * the durable run intentionally remains RUNNING with its last committed checkpoint so a later
     * invocation or another node can resume it. The extra probe row is never processed early.
     */
    public Mono<SourceBackfillRun> runBatch(String runKey, int batchSize) {
        if (batchSize < 1 || batchSize > 10_000) {
            return Mono.error(new IllegalArgumentException("batchSize must be between 1 and 10000"));
        }
        String initialCheckpoint = checkpointJson(null, SourceBackfillCounters.none());
        return backfillService.start(runKey, initialCheckpoint)
                .flatMap(run -> {
                    validateCheckpointCounters(run);
                    return run.status().terminal() ? Mono.just(run) : continueBatch(run, batchSize);
                });
    }

    private Mono<SourceBackfillRun> continueBatch(SourceBackfillRun initialRun, int batchSize) {
        UUID afterFileId = checkpointFileId(initialRun.checkpointJson());
        return persistence.findFilesAfter(afterFileId)
                .take((long) batchSize + 1L)
                .collectList()
                .flatMap(files -> {
                    boolean hasMore = files.size() > batchSize;
                    List<LegacyFileRecord> batch = hasMore
                            ? files.subList(0, batchSize)
                            : files;
                    AtomicReference<SourceBackfillRun> currentRun = new AtomicReference<>(initialRun);
                    return reactor.core.publisher.Flux.fromIterable(batch)
                            .concatMap(file -> itemService.backfill(file, initialRun.runId())
                                    .onErrorReturn(LegacyFileBackfillOutcome.failed(file.fileId()))
                                    .flatMap(outcome -> recordOutcome(currentRun.get(), outcome))
                                    .doOnNext(currentRun::set), 1)
                            .then(Mono.defer(() -> hasMore
                                    ? Mono.just(currentRun.get())
                                    : finish(currentRun.get())));
                });
    }

    private Mono<SourceBackfillRun> continueRun(SourceBackfillRun initialRun) {
        UUID afterFileId = checkpointFileId(initialRun.checkpointJson());
        AtomicReference<SourceBackfillRun> currentRun = new AtomicReference<>(initialRun);
        return persistence.findFilesAfter(afterFileId)
                .concatMap(file -> itemService.backfill(file, initialRun.runId())
                        .onErrorReturn(LegacyFileBackfillOutcome.failed(file.fileId()))
                        .flatMap(outcome -> recordOutcome(currentRun.get(), outcome))
                        .doOnNext(currentRun::set), 1)
                .then(Mono.defer(() -> finish(currentRun.get())));
    }

    private Mono<SourceBackfillRun> recordOutcome(
            SourceBackfillRun run,
            LegacyFileBackfillOutcome outcome
    ) {
        SourceBackfillCounters updatedCounters = run.counters().plus(outcome.counterDelta());
        return backfillService.recordProgress(
                run.runId(),
                run.optimisticVersion(),
                outcome.counterDelta(),
                checkpointJson(outcome.fileId(), updatedCounters)
        );
    }

    private Mono<SourceBackfillRun> finish(SourceBackfillRun run) {
        SourceBackfillStatus status;
        String errorCode = null;
        String errorMessage = null;
        if (run.counters().failed() > 0) {
            status = SourceBackfillStatus.FAILED;
            errorCode = FAILED_RUN_CODE;
            errorMessage = "One or more legacy source rows could not be backfilled.";
        } else if (run.counters().quarantined() > 0) {
            status = SourceBackfillStatus.COMPLETED_WITH_QUARANTINE;
        } else {
            status = SourceBackfillStatus.COMPLETED;
        }
        return backfillService.finish(
                run.runId(),
                run.optimisticVersion(),
                status,
                errorCode,
                errorMessage
        );
    }

    private String checkpointJson(UUID lastFileId, SourceBackfillCounters counters) {
        Map<String, Object> checkpoint = new LinkedHashMap<>();
        checkpoint.put("lastFileId", lastFileId == null ? null : lastFileId.toString());
        checkpoint.put("discovered", counters.discovered());
        checkpoint.put("migrated", counters.migrated());
        checkpoint.put("reconciled", counters.reconciled());
        checkpoint.put("quarantined", counters.quarantined());
        checkpoint.put("failed", counters.failed());
        try {
            return objectMapper.writeValueAsString(checkpoint);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize legacy backfill checkpoint", error);
        }
    }

    private UUID checkpointFileId(String checkpointJson) {
        try {
            JsonNode value = objectMapper.readTree(checkpointJson);
            JsonNode lastFileId = value.path("lastFileId");
            return lastFileId.isMissingNode() || lastFileId.isNull() || lastFileId.asText().isBlank()
                    ? null
                    : UUID.fromString(lastFileId.asText());
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new IllegalStateException("Legacy backfill checkpoint is invalid", error);
        }
    }

    private void validateCheckpointCounters(SourceBackfillRun run) {
        try {
            JsonNode checkpoint = objectMapper.readTree(run.checkpointJson());
            SourceBackfillCounters counters = run.counters();
            boolean matches = checkpoint.path("discovered").asLong(-1) == counters.discovered()
                    && checkpoint.path("migrated").asLong(-1) == counters.migrated()
                    && checkpoint.path("reconciled").asLong(-1) == counters.reconciled()
                    && checkpoint.path("quarantined").asLong(-1) == counters.quarantined()
                    && checkpoint.path("failed").asLong(-1) == counters.failed();
            if (!matches) {
                throw new IllegalStateException("Legacy backfill checkpoint counters do not match run counters");
            }
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Legacy backfill checkpoint is invalid", error);
        }
    }
}
