package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * AES-GCM private storage boundary for source-derived semantic payloads.
 */
public interface PushSemanticPrivateArtifactPort {

    int MAX_PAYLOAD_BYTES = 131_072;

    Mono<StoredSemanticArtifact> store(
            SemanticArtifactCoordinate coordinate,
            byte[] plaintext
    );

    Mono<byte[]> read(
            SemanticArtifactCoordinate coordinate,
            StoredSemanticArtifact stored
    );

    Mono<Void> delete(
            SemanticArtifactCoordinate coordinate,
            StoredSemanticArtifact stored
    );

    /**
     * Deletes one exact artifact only after a durable lifecycle fence has
     * made the immutable path unavailable to writers and readers.
     */
    default Mono<Void> deleteRetained(
            SemanticArtifactPathCoordinate coordinate,
            SemanticArtifactCleanupConfirmation confirmation
    ) {
        return Mono.error(new UnsupportedOperationException(
                "Retained semantic artifact cleanup is not supported"
        ));
    }

    /**
     * Read-only, bounded traversal of the dedicated semantic namespace.
     * A filesystem candidate never grants deletion authority by itself.
     */
    default Mono<List<SemanticArtifactOrphanCandidate>> findOrphanCandidates(
            SemanticArtifactOrphanCutoff cutoff
    ) {
        return Mono.error(new UnsupportedOperationException(
                "Semantic artifact orphan discovery is not supported"
        ));
    }

    enum SemanticArtifactKind {
        BATCH_INPUT,
        STAGE_RESULT
    }

    record SemanticArtifactPathCoordinate(
            UUID projectId,
            UUID runId,
            SemanticArtifactKind kind,
            UUID artifactId
    ) {

        public SemanticArtifactPathCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(artifactId, "artifactId");
        }

        public String locator() {
            return "pushquality://projects/" + projectId
                    + "/runs/" + runId
                    + "/semantic/" + directory(kind)
                    + "/" + artifactId;
        }

        private static String directory(SemanticArtifactKind kind) {
            return kind == SemanticArtifactKind.BATCH_INPUT
                    ? "batches"
                    : "results";
        }
    }

    /**
     * Capability issued by the database lifecycle owner after a fenced state
     * transition. It intentionally carries no user-controlled path.
     */
    record SemanticArtifactCleanupConfirmation(
            UUID artifactId,
            UUID fenceToken,
            Instant databaseObservedAt
    ) {

        public SemanticArtifactCleanupConfirmation {
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(fenceToken, "fenceToken");
            Objects.requireNonNull(
                    databaseObservedAt,
                    "databaseObservedAt"
            );
        }
    }

    record SemanticArtifactOrphanCutoff(
            Instant lastModifiedAtOrBefore,
            int limit,
            SemanticArtifactOrphanCursor afterExclusive
    ) {

        public SemanticArtifactOrphanCutoff(
                Instant lastModifiedAtOrBefore,
                int limit
        ) {
            this(lastModifiedAtOrBefore, limit, null);
        }

        public SemanticArtifactOrphanCutoff {
            Objects.requireNonNull(
                    lastModifiedAtOrBefore,
                    "lastModifiedAtOrBefore"
            );
            if (limit < 1 || limit > 500) {
                throw new IllegalArgumentException(
                        "Semantic orphan discovery limit must be within [1, 500]"
                );
            }
        }
    }

    /**
     * Opaque deterministic continuation. Codes 3 and 4 are intentionally
     * disjoint from the general source/staging scanner cursor namespace.
     */
    record SemanticArtifactOrphanCursor(String value)
            implements Comparable<SemanticArtifactOrphanCursor> {

        public SemanticArtifactOrphanCursor {
            if (!validCursor(value)) {
                throw new IllegalArgumentException(
                        "Semantic artifact orphan cursor is invalid"
                );
            }
        }

        static SemanticArtifactOrphanCursor forArtifact(
                SemanticArtifactPathCoordinate coordinate
        ) {
            String kind = coordinate.kind() == SemanticArtifactKind.BATCH_INPUT
                    ? "3"
                    : "4";
            return new SemanticArtifactOrphanCursor(
                    coordinate.projectId() + "/" + coordinate.runId()
                            + "/" + kind + "/" + coordinate.artifactId()
            );
        }

        @Override
        public int compareTo(SemanticArtifactOrphanCursor other) {
            return value.compareTo(
                    Objects.requireNonNull(other, "other").value
            );
        }

        private static boolean validCursor(String candidate) {
            if (candidate == null || candidate.length() > 112) {
                return false;
            }
            String[] parts = candidate.split("/", -1);
            return parts.length == 4
                    && canonicalUuid(parts[0])
                    && canonicalUuid(parts[1])
                    && ("3".equals(parts[2]) || "4".equals(parts[2]))
                    && canonicalUuid(parts[3]);
        }

        private static boolean canonicalUuid(String candidate) {
            try {
                return UUID.fromString(candidate).toString().equals(candidate);
            } catch (IllegalArgumentException ignored) {
                return false;
            }
        }
    }

    record SemanticArtifactOrphanCandidate(
            SemanticArtifactPathCoordinate coordinate,
            Instant lastModifiedAt
    ) {

        public SemanticArtifactOrphanCandidate {
            Objects.requireNonNull(coordinate, "coordinate");
            Objects.requireNonNull(lastModifiedAt, "lastModifiedAt");
        }

        public SemanticArtifactOrphanCursor cursor() {
            return SemanticArtifactOrphanCursor.forArtifact(coordinate);
        }
    }

    record SemanticArtifactCoordinate(
            UUID projectId,
            UUID runId,
            UUID semanticBatchId,
            SemanticTaskType taskType,
            SemanticArtifactKind kind,
            UUID artifactId,
            UUID stageAttemptId,
            Instant retentionDeadline
    ) {

        public SemanticArtifactCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(retentionDeadline, "retentionDeadline");
            if ((kind == SemanticArtifactKind.STAGE_RESULT)
                    != (stageAttemptId != null)) {
                throw new IllegalArgumentException(
                        "stage attempt binding is invalid"
                );
            }
        }

        public SemanticArtifactPathCoordinate pathCoordinate() {
            return new SemanticArtifactPathCoordinate(
                    projectId,
                    runId,
                    kind,
                    artifactId
            );
        }

        @Override
        public String toString() {
            return "SemanticArtifactCoordinate[projectId=" + projectId
                    + ", runId=" + runId
                    + ", semanticBatchId=" + semanticBatchId
                    + ", taskType=" + taskType
                    + ", kind=" + kind
                    + ", artifactId=" + artifactId
                    + ", stageAttemptId=" + stageAttemptId
                    + "]";
        }
    }

    record StoredSemanticArtifact(
            String locator,
            String plaintextSha256,
            int plaintextBytes
    ) {

        public StoredSemanticArtifact {
            if (locator == null
                    || !locator.matches(
                    "pushquality://projects/[0-9a-f-]{36}/runs/"
                            + "[0-9a-f-]{36}/semantic/"
                            + "(?:batches|results)/[0-9a-f-]{36}"
            )) {
                throw new IllegalArgumentException(
                        "semantic artifact locator is invalid"
                );
            }
            if (plaintextSha256 == null
                    || !plaintextSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "semantic artifact digest is invalid"
                );
            }
            if (plaintextBytes < 1
                    || plaintextBytes > MAX_PAYLOAD_BYTES) {
                throw new IllegalArgumentException(
                        "semantic artifact size is invalid"
                );
            }
        }
    }
}
