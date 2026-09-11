package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceAccess;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RescoreCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Owns run admission and source-availability reads.
 */
public interface PushRunRepositoryPort {

    record ReplaceDraftSource(
        UUID runId,
        UUID projectId,
        String ownerId,
        long expectedVersion,
        String sourceSha256,
        byte[] sourceBytes,
        Preflight preflight,
        String sourceFilename
    ) {

        public ReplaceDraftSource {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            if (ownerId == null || ownerId.isBlank()) {
                throw new IllegalArgumentException("ownerId is required");
            }
            if (expectedVersion < 0) {
                throw new IllegalArgumentException("expectedVersion is invalid");
            }
            if (sourceSha256 == null || !sourceSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("sourceSha256 is invalid");
            }
            sourceBytes = Objects.requireNonNull(sourceBytes, "sourceBytes").clone();
            if (sourceBytes.length == 0) {
                throw new IllegalArgumentException("sourceBytes must not be empty");
            }
            Objects.requireNonNull(preflight, "preflight");
            if (sourceFilename == null || sourceFilename.isBlank()
                || sourceFilename.length() > 255) {
                throw new IllegalArgumentException("sourceFilename is invalid");
            }
        }

        @Override
        public byte[] sourceBytes() {
            return sourceBytes.clone();
        }
    }

    Mono<Run> insertDraft(Run draft, long sourceBytes);

    Mono<Run> replaceDraftSource(ReplaceDraftSource replacement);

    Mono<Run> findById(UUID runId);

    /**
     * Reads the private immutable input snapshot needed to prepare a new
     * rescore run. It is intentionally separate from the public run
     * projection, which must never expose the snapshot payload.
     */
    Mono<Map<String, Object>> findInputSnapshot(UUID runId);

    /** Returns the durable V1 HTTP contract negotiated when the source was uploaded. */
    Mono<String> findAuditApiVersion(
        UUID projectId,
        UUID runId
    );

    Mono<SourceAccess> findSourceAccess(UUID runId);

    Mono<PublishedProfile> findPublishedProfile(UUID projectId, UUID profileId);

    Flux<EvaluationProfileOption> listPublishedProfiles(UUID projectId);

    Mono<Run> start(StartCommit commit);

    /** Exact persisted admission identity, including the private frozen input snapshot. */
    Mono<Boolean> matchesPreparedStart(StartCommit commit);

    Mono<Run> findRescoreByIdempotency(
        UUID projectId,
        String ownerId,
        UUID parentRunId,
        UUID profileId,
        int profileVersion,
        String idempotencyKeyHash
    );

    Mono<Run> rescore(RescoreCommit commit);
}
