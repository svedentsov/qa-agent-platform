package com.svedentsov.qa.pushquality.dataset.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Allocates one exact successor revision for the new temporal dataset model.
 * A stale or missing aggregate is intentionally not resolved through a latest
 * fallback; callers must read and retry with an explicit revision.
 */
public interface PushDatasetRevisionAllocator {

    Mono<AllocationResult> allocate(AllocateCommand command);

    record AllocateCommand(
        UUID projectId,
        UUID datasetId,
        long expectedRevision,
        String actor,
        Instant updatedAt
    ) {
        public AllocateCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "expectedRevision must be positive"
                );
            }
            if (actor.isBlank()) {
                throw new IllegalArgumentException("actor must not be blank");
            }
        }
    }

    sealed interface AllocationResult permits Allocated, Stale {
    }

    record Allocated(long revision, long lockVersion)
            implements AllocationResult {
        public Allocated {
            if (revision < 1) {
                throw new IllegalArgumentException("revision must be positive");
            }
            if (lockVersion < 0) {
                throw new IllegalArgumentException(
                    "lockVersion must not be negative"
                );
            }
        }
    }

    record Stale(long expectedRevision) implements AllocationResult {
        public Stale {
            if (expectedRevision < 1) {
                throw new IllegalArgumentException(
                    "expectedRevision must be positive"
                );
            }
        }
    }
}
