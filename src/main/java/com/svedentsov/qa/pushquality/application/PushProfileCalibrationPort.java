package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationAggregate;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .JobStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;

/** PostgreSQL-owned durable queue and one-shot corpus claim boundary. */
public interface PushProfileCalibrationPort {

    Mono<CalibrationJobView> start(StartCalibrationCommand command);

    Mono<CalibrationJobView> find(
            UUID projectId,
            UUID draftId,
            UUID jobId
    );

    Flux<CalibrationJobView> list(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    );

    Mono<CalibrationJobView> findCurrentPassed(
            UUID projectId,
            SemanticTaskType taskType,
            String taskFingerprint,
            Instant now
    );

    Mono<ClaimedCalibrationJob> claim(
            String workerId,
            Duration leaseDuration
    );

    Mono<Void> markExposed(
            ClaimedCalibrationJob claimed,
            Instant exposedAt
    );

    Mono<Void> progress(
            ClaimedCalibrationJob claimed,
            int completed,
            int total,
            Instant observedAt
    );

    Mono<Boolean> renew(
            ClaimedCalibrationJob claimed,
            Duration leaseDuration
    );

    Mono<QueueSnapshot> queueSnapshot(Instant observedAt);

    Mono<CalibrationJobView> complete(
            CompleteCalibrationCommand command
    );

    record StartCalibrationCommand(
            UUID jobId,
            UUID projectId,
            UUID draftId,
            long draftRevision,
            UUID profileFamilyId,
            CheckKind kind,
            PromptBinding prompt,
            String modelRuntimeFingerprint,
            String taskFingerprint,
            String calibrationFingerprint,
            String corpusVersion,
            String corpusManifestDigest,
            String oracleVersion,
            String locale,
            int total,
            String idempotencyKeyHash,
            String requestFingerprint,
            String actorId,
            Instant requestedAt
    ) {

        public StartCalibrationCommand {
            Objects.requireNonNull(jobId, "jobId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if (draftRevision < 1 || total < 1) {
                throw new IllegalArgumentException(
                        "Calibration start counters are invalid"
                );
            }
            kind = Objects.requireNonNull(kind, "kind");
            prompt = Objects.requireNonNull(prompt, "prompt");
            hash(modelRuntimeFingerprint, "modelRuntimeFingerprint");
            hash(taskFingerprint, "taskFingerprint");
            hash(calibrationFingerprint, "calibrationFingerprint");
            text(corpusVersion, "corpusVersion", 120);
            hash(corpusManifestDigest, "corpusManifestDigest");
            text(oracleVersion, "oracleVersion", 120);
            text(locale, "locale", 40);
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
            text(actorId, "actorId", 255);
            Objects.requireNonNull(requestedAt, "requestedAt");
        }
    }

    record ClaimedCalibrationJob(
            CalibrationJobView job,
            String workerId,
            UUID leaseToken,
            Instant leaseExpiresAt
    ) {

        public ClaimedCalibrationJob {
            job = Objects.requireNonNull(job, "job");
            if (job.status() != JobStatus.RUNNING) {
                throw new IllegalArgumentException(
                        "Claimed calibration job must be running"
                );
            }
            text(workerId, "workerId", 255);
            Objects.requireNonNull(leaseToken, "leaseToken");
            leaseExpiresAt = Objects.requireNonNull(
                    leaseExpiresAt,
                    "leaseExpiresAt"
            );
        }
    }

    record CompleteCalibrationCommand(
            ClaimedCalibrationJob claimed,
            JobStatus status,
            CalibrationAggregate aggregate,
            String failureCode,
            Instant completedAt,
            Instant reportExpiresAt
    ) {

        public CompleteCalibrationCommand {
            claimed = Objects.requireNonNull(claimed, "claimed");
            status = Objects.requireNonNull(status, "status");
            if (status != JobStatus.PASSED && status != JobStatus.FAILED) {
                throw new IllegalArgumentException(
                        "Calibration completion must be terminal"
                );
            }
            if (aggregate == null && failureCode == null) {
                throw new IllegalArgumentException(
                        "Calibration completion has no safe result"
                );
            }
            if (failureCode != null
                    && !failureCode.matches("[A-Z][A-Z0-9_]{1,95}")) {
                throw new IllegalArgumentException(
                        "Calibration failure code is invalid"
                );
            }
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            if (reportExpiresAt != null
                    && (status != JobStatus.PASSED
                    || claimed.job().kind() != CheckKind.ACCEPTANCE
                    || !reportExpiresAt.isAfter(completedAt))) {
                throw new IllegalArgumentException(
                        "Calibration report expiry is invalid"
                );
            }
        }
    }

    private static void hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void text(String value, String field, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }
}
