package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Durable, content-free progress boundary for an autonomous Golden lifecycle. */
public interface PushGoldenPipelineRunPort {

    record StartCommand(
        UUID runId,
        UUID projectId,
        UUID programId,
        String configurationFingerprint,
        String requestFingerprint,
        String idempotencyKeyHash,
        String workerId,
        UUID fencingToken,
        int requiredDatasets,
        Instant observedAt,
        Instant leaseUntil
    ) {
    }

    record DatasetProgress(
        UUID goldenDatasetId,
        String evaluatorCode,
        String stage,
        int stageRank,
        String status,
        int completedCount,
        int requiredCount,
        String failureCode,
        long revision,
        Instant updatedAt
    ) {
    }

    record HeartbeatCommand(
        UUID runId,
        UUID projectId,
        long expectedRevision,
        String workerId,
        UUID fencingToken,
        long fenceGeneration,
        String stage,
        int stageRank,
        String status,
        int stageCompleted,
        int stageRequired,
        int sourceItemCount,
        int packetCount,
        String currentEvaluatorCode,
        String failureCode,
        Instant observedAt,
        Instant leaseUntil,
        List<DatasetProgress> datasets
    ) {
        public HeartbeatCommand {
            datasets = List.copyOf(datasets);
        }
    }

    record Run(
        UUID id,
        UUID projectId,
        UUID programId,
        String configurationFingerprint,
        String stage,
        int stageRank,
        String status,
        int stageCompleted,
        int stageRequired,
        int sourceItemCount,
        int packetCount,
        String currentEvaluatorCode,
        String failureCode,
        String workerId,
        UUID fencingToken,
        long fenceGeneration,
        Instant leaseUntil,
        Instant heartbeatAt,
        long revision,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt,
        List<DatasetProgress> datasets,
        boolean idempotentReplay
    ) {
        public Run {
            datasets = List.copyOf(datasets);
        }

        public Run replayed() {
            return new Run(
                id, projectId, programId, configurationFingerprint, stage,
                stageRank, status, stageCompleted, stageRequired,
                sourceItemCount, packetCount, currentEvaluatorCode,
                failureCode, workerId, fencingToken, fenceGeneration,
                leaseUntil, heartbeatAt, revision, startedAt, updatedAt,
                completedAt, datasets, true
            );
        }
    }

    Mono<Run> startOrResume(StartCommand command);

    Mono<Run> heartbeat(HeartbeatCommand command);

    Mono<Run> find(UUID projectId, UUID runId);

    Mono<Run> findLatest(UUID projectId, UUID programId);

    Flux<Run> listHistory(UUID projectId, UUID programId, int limit);
}
