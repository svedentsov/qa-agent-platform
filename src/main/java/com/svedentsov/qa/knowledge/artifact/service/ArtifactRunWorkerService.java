package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.dto.ArtifactWorkerSettingsDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class ArtifactRunWorkerService {

    private final ArtifactRunPreviewService previewService;
    private final ArtifactDecompositionBatchService batchService;
    private final AtomicBoolean dispatching = new AtomicBoolean(false);
    private final AtomicBoolean recovering = new AtomicBoolean(false);

    @Value("${app.artifact-agent.worker.enabled:true}")
    private boolean enabled;

    @Value("${app.artifact-agent.worker.batch-size:4}")
    private int batchSize = 4;

    @Value("${app.artifact-agent.worker.stage-dispatch-size:0}")
    private int stageDispatchSize = 0;

    @Value("${app.artifact-agent.worker.run-fetch-size:0}")
    private int runFetchSize = 0;

    @Value("${app.artifact-agent.worker.run-concurrency:2}")
    private int runConcurrency = 2;

    @Value("${app.artifact-agent.worker.poll-delay-ms:5000}")
    private long pollDelayMs = 5_000L;

    @Value("${app.artifact-agent.worker.stale-recovery-enabled:true}")
    private boolean staleRecoveryEnabled = true;

    @Value("${app.artifact-agent.worker.stale-recovery-timeout-ms:1800000}")
    private long staleRecoveryTimeoutMs = 1_800_000L;

    @Value("${app.artifact-agent.worker.stale-recovery-delay-ms:60000}")
    private long staleRecoveryDelayMs = 60_000L;

    @Value("${app.artifact-agent.worker.stale-recovery-batch-size:10}")
    private int staleRecoveryBatchSize = 10;

    @Scheduled(fixedDelayString = "${app.artifact-agent.worker.poll-delay-ms:5000}")
    public void dispatchQueuedRuns() {
        if (!enabled) {
            return;
        }
        dispatchOnce()
                .doOnError(error -> log.warn("Artifact run worker dispatch failed", error))
                .subscribe(
                        processed -> {
                            if (processed > 0) {
                                log.info("Artifact run worker processed {} queued run(s)", processed);
                            }
                        },
                        error -> log.warn("Artifact run worker stopped with an error", error)
                );
    }

    public Mono<Long> dispatchOnce() {
        if (!dispatching.compareAndSet(false, true)) {
            return Mono.just(0L);
        }
        int safeStageDispatchSize = safeStageDispatchSize();
        int safeRunFetchSize = safeRunFetchSize();
        int safeRunConcurrency = safeRunConcurrency();
        return batchService.dispatchQueuedBatchStages(safeStageDispatchSize)
                .thenMany(previewService.executeQueuedRuns(safeRunFetchSize, safeRunConcurrency))
                .flatMap(response -> refreshBatchState(response)
                        .thenReturn(response), safeRunConcurrency)
                .count()
                .doFinally(signal -> dispatching.set(false));
    }

    @Scheduled(fixedDelayString = "${app.artifact-agent.worker.stale-recovery-delay-ms:60000}")
    public void recoverStaleRuns() {
        if (!enabled || !staleRecoveryEnabled) {
            return;
        }
        recoverStaleRunsOnce()
                .doOnError(error -> log.warn("Artifact stale run recovery failed", error))
                .subscribe(
                        recovered -> {
                            if (recovered > 0) {
                                log.warn("Artifact stale run recovery completed for {} run(s)", recovered);
                            }
                        },
                        error -> log.warn("Artifact stale run recovery stopped with an error", error)
                );
    }

    public Mono<Long> recoverStaleRunsOnce() {
        if (!recovering.compareAndSet(false, true)) {
            return Mono.just(0L);
        }
        Duration timeout = Duration.ofMillis(Math.max(60_000L, staleRecoveryTimeoutMs));
        int safeLimit = Math.max(1, staleRecoveryBatchSize);
        return previewService.recoverStaleRunningRuns(timeout, safeLimit)
                .concatMap(run -> batchService.refreshBatchesForRun(run.getId()).thenReturn(run))
                .count()
                .doFinally(signal -> recovering.set(false));
    }

    public Mono<ArtifactWorkerSettingsDto> settings() {
        long safeRecoveryTimeoutMs = Math.max(60_000L, staleRecoveryTimeoutMs);
        return Mono.just(new ArtifactWorkerSettingsDto(
                enabled,
                Math.max(1, batchSize),
                stageDispatchSize,
                safeStageDispatchSize(),
                runFetchSize,
                safeRunFetchSize(),
                runConcurrency,
                safeRunConcurrency(),
                dispatching.get(),
                Math.max(1L, pollDelayMs),
                staleRecoveryEnabled,
                safeRecoveryTimeoutMs,
                safeRecoveryTimeoutMs / 1000L,
                Math.max(1L, staleRecoveryDelayMs),
                Math.max(1, staleRecoveryBatchSize),
                recovering.get()
        ));
    }

    private Mono<Void> refreshBatchState(com.svedentsov.qa.knowledge.artifact.dto.ArtifactRunPreviewResponse response) {
        if (response == null || response.run() == null || response.run().id() == null) {
            return Mono.empty();
        }
        return batchService.refreshBatchesForRun(response.run().id())
                .doOnError(error -> log.warn("Artifact batch state refresh failed for run {}", response.run().id(), error))
                .onErrorResume(error -> Mono.empty());
    }

    private int safeStageDispatchSize() {
        return Math.max(1, stageDispatchSize > 0 ? stageDispatchSize : batchSize);
    }

    private int safeRunFetchSize() {
        return Math.max(1, runFetchSize > 0 ? runFetchSize : batchSize);
    }

    private int safeRunConcurrency() {
        return Math.max(1, Math.min(runConcurrency, safeRunFetchSize()));
    }
}
