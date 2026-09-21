package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Canonical audit boundary for dataset mutations; payload values never cross it. */
public interface PushDatasetAuditPort {

    enum Operation {
        CREATED,
        UPDATED,
        ARCHIVED,
        RESTORED,
        DELETED,
        LABELED,
        REVIEWED,
        ADJUDICATED,
        PUBLISHED
    }

    sealed interface Mutation permits DatasetMutation, ItemMutation, RevisionMutation,
            ReadyManifestPublication {
        UUID projectId();
        UUID targetId();
        long revision();
        Operation operation();
        Instant occurredAt();
    }

    record DatasetMutation(
        UUID projectId,
        UUID datasetId,
        DatasetPurpose purpose,
        DatasetStatus status,
        long revision,
        Operation operation,
        Instant occurredAt
    ) implements Mutation {
        @Override public UUID targetId() { return datasetId; }
    }

    record ItemMutation(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle,
        long revision,
        Operation operation,
        Instant occurredAt
    ) implements Mutation {
        @Override public UUID targetId() { return itemId; }
    }

    record RevisionMutation(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        long revisionNumber,
        long datasetRevision,
        DatasetPurpose purpose,
        int itemCount,
        Operation operation,
        Instant occurredAt
    ) implements Mutation {
        @Override public UUID targetId() { return revisionId; }
        @Override public long revision() { return revisionNumber; }

        public static RevisionMutation created(DatasetRevision revision) {
            return new RevisionMutation(
                revision.projectId(), revision.datasetId(), revision.id(),
                revision.revisionNumber(), revision.datasetRevision(),
                revision.purpose(), revision.itemCount(), Operation.CREATED,
                revision.createdAt()
            );
        }
    }

    /**
     * Safe manifest publication fact. It carries only immutable coordinates,
     * counts and the canonical hash; raw dataset content never crosses audit.
     */
    record ReadyManifestPublication(
        UUID projectId,
        UUID datasetId,
        UUID manifestId,
        long revision,
        DatasetPurpose purpose,
        String manifestSha256,
        int itemCount,
        Instant occurredAt
    ) implements Mutation {
        public ReadyManifestPublication {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(manifestId, "manifestId");
            if (revision < 1 || itemCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_AUDIT_COORDINATES_INVALID"
                );
            }
            Objects.requireNonNull(purpose, "purpose");
            if (manifestSha256 == null
                || !manifestSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_AUDIT_HASH_INVALID"
                );
            }
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

        @Override public UUID targetId() { return manifestId; }
        @Override public Operation operation() { return Operation.PUBLISHED; }
    }

    Mono<Void> write(Mutation mutation);
}
