package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class PushEvaluationPorts {

    private PushEvaluationPorts() {
    }

    public record ArtifactRunCoordinate(UUID projectId, UUID runId) {

        public ArtifactRunCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
        }
    }

    public record StagedLeaseCoordinate(
            ArtifactRunCoordinate run,
            UUID leaseToken
    ) {

        public StagedLeaseCoordinate {
            Objects.requireNonNull(run, "run");
            Objects.requireNonNull(leaseToken, "leaseToken");
        }
    }

    /**
     * Capability marker issued only after the retention repository has checked
     * the exact coordinate under its database claim/lease.
     */
    public record DatabaseCleanupConfirmation(
            boolean databaseConfirmed,
            Instant databaseObservedAt
    ) {

        public DatabaseCleanupConfirmation {
            if (!databaseConfirmed) {
                throw new IllegalArgumentException(
                        "Artifact cleanup requires database confirmation"
                );
            }
            Objects.requireNonNull(databaseObservedAt, "databaseObservedAt");
        }
    }

    public record ArtifactCleanupPage(int deleted, boolean complete) {

        public ArtifactCleanupPage {
            if (deleted < 0 || deleted > 500) {
                throw new IllegalArgumentException(
                        "Artifact cleanup page size must be within [0, 500]"
                );
            }
        }
    }

    public record ArtifactOrphanCutoff(
            Instant lastModifiedAtOrBefore,
            int limit,
            ArtifactOrphanCursor afterExclusive
    ) {

        public ArtifactOrphanCutoff(
                Instant lastModifiedAtOrBefore,
                int limit
        ) {
            this(lastModifiedAtOrBefore, limit, null);
        }

        public ArtifactOrphanCutoff {
            Objects.requireNonNull(
                    lastModifiedAtOrBefore,
                    "lastModifiedAtOrBefore"
            );
            if (limit < 1 || limit > 500) {
                throw new IllegalArgumentException(
                        "Artifact orphan discovery limit must be within [1, 500]"
                );
            }
        }
    }

    /**
     * Opaque, deterministic continuation for the filesystem orphan scan.
     *
     * <p>The canonical value is safe to persist but is never interpreted as
     * a filesystem path.</p>
     */
    public record ArtifactOrphanCursor(String value)
            implements Comparable<ArtifactOrphanCursor> {

        public ArtifactOrphanCursor {
            if (!validOrphanCursor(value)) {
                throw new IllegalArgumentException(
                        "Artifact orphan cursor is invalid"
                );
            }
        }

        static ArtifactOrphanCursor source(
                ArtifactRunCoordinate run,
                SourceArtifactKind kind
        ) {
            String suffix = kind == SourceArtifactKind.COMMITTED_SOURCE
                    ? "0"
                    : "1";
            return new ArtifactOrphanCursor(
                    run.projectId() + "/" + run.runId() + "/" + suffix
            );
        }

        static ArtifactOrphanCursor staged(StagedLeaseCoordinate lease) {
            return new ArtifactOrphanCursor(
                    lease.run().projectId() + "/" + lease.run().runId()
                            + "/2/" + lease.leaseToken()
            );
        }

        @Override
        public int compareTo(ArtifactOrphanCursor other) {
            return value.compareTo(
                    Objects.requireNonNull(other, "other").value
            );
        }

        private static boolean validOrphanCursor(String candidate) {
            if (candidate == null || candidate.length() > 112) {
                return false;
            }
            String[] parts = candidate.split("/", -1);
            if (parts.length < 3 || parts.length > 4
                    || !canonicalUuid(parts[0])
                    || !canonicalUuid(parts[1])) {
                return false;
            }
            if ("2".equals(parts[2])) {
                return parts.length == 4 && canonicalUuid(parts[3]);
            }
            return parts.length == 3
                    && ("0".equals(parts[2]) || "1".equals(parts[2]));
        }

        private static boolean canonicalUuid(String candidate) {
            try {
                return UUID.fromString(candidate).toString().equals(candidate);
            } catch (IllegalArgumentException ignored) {
                return false;
            }
        }
    }

    public enum SourceArtifactKind {
        COMMITTED_SOURCE,
        UPLOAD_PARTIAL
    }

    public sealed interface ArtifactOrphanCandidate permits
            SourceArtifactCandidate,
            StagedLeaseArtifactCandidate {

        Instant lastModifiedAt();

        ArtifactOrphanCursor cursor();
    }

    public record SourceArtifactCandidate(
            ArtifactRunCoordinate run,
            SourceArtifactKind kind,
            Instant lastModifiedAt
    ) implements ArtifactOrphanCandidate {

        public SourceArtifactCandidate {
            Objects.requireNonNull(run, "run");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(lastModifiedAt, "lastModifiedAt");
        }

        @Override
        public ArtifactOrphanCursor cursor() {
            return ArtifactOrphanCursor.source(run, kind);
        }
    }

    public record StagedLeaseArtifactCandidate(
            StagedLeaseCoordinate lease,
            Instant lastModifiedAt
    ) implements ArtifactOrphanCandidate {

        public StagedLeaseArtifactCandidate {
            Objects.requireNonNull(lease, "lease");
            Objects.requireNonNull(lastModifiedAt, "lastModifiedAt");
        }

        @Override
        public ArtifactOrphanCursor cursor() {
            return ArtifactOrphanCursor.staged(lease);
        }
    }

    @FunctionalInterface
    public interface ArtifactReader<T> {
        T read(InputStream plaintext) throws Exception;
    }

    @FunctionalInterface
    public interface ArtifactWriter {
        void write(java.io.OutputStream plaintext) throws Exception;
    }

    @FunctionalInterface
    public interface ReactiveArtifactWriter {
        Mono<Void> write(java.io.OutputStream plaintext);
    }

    public record StoredArtifact(String locator, String plaintextSha256, long plaintextBytes) {
    }

    public record SourceAccess(
            UUID runId,
            UUID projectId,
            SourceState sourceState,
            Instant observedAt
    ) {

        public SourceAccess {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sourceState, "sourceState");
            Objects.requireNonNull(observedAt, "observedAt");
        }

        public boolean available() {
            return sourceState == SourceState.AVAILABLE;
        }
    }

    public interface IngestionArtifactBatch {

        Mono<Void> promote();

        /**
         * Deletes promoted artifacts whose immutable content revision already
         * points at a different canonical run coordinate.
         */
        default Mono<Void> deletePublished(List<UUID> rowIds) {
            return Mono.empty();
        }

        Mono<Void> rollback(boolean advancingCheckpoint);

        Mono<Void> discardStaging();

        static IngestionArtifactBatch none() {
            return new IngestionArtifactBatch() {
                @Override
                public Mono<Void> promote() {
                    return Mono.empty();
                }

                @Override
                public Mono<Void> deletePublished(List<UUID> rowIds) {
                    return Mono.empty();
                }

                @Override
                public Mono<Void> rollback(boolean advancingCheckpoint) {
                    return Mono.empty();
                }

                @Override
                public Mono<Void> discardStaging() {
                    return Mono.empty();
                }
            };
        }
    }

}
