package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistence port for one temporal dataset command transaction.
 *
 * <p>Callers hold the surrounding reactive transaction. The lock methods lock
 * the aggregate identity row before a conditional revision allocation, so no
 * mutation can derive a successor from a stale temporal state.</p>
 */
public interface PushDatasetTemporalMutationPort {

    Mono<CurrentDataset> create(CreateDatasetCommand command);

    Mono<CurrentDataset> lockCurrent(UUID projectId, UUID datasetId);

    Mono<CurrentItem> lockCurrentItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long currentRevision
    );

    Flux<CurrentItem> listCurrentItems(
        UUID projectId,
        UUID datasetId,
        long currentRevision
    );

    Flux<UUID> listUnresolvedDuplicateItemIds(
        UUID projectId,
        UUID datasetId,
        long currentRevision
    );

    Mono<Void> appendDescriptor(DescriptorRevisionCommand command);

    Mono<Void> appendItem(CreateItemCommand command);

    Mono<Void> appendItemRevision(ItemRevisionCommand command);

    Mono<DependencySummary> dependencies(UUID projectId, UUID datasetId);

    record CurrentDataset(
        UUID projectId,
        UUID datasetId,
        UUID descriptorVersionId,
        long currentRevision,
        String datasetKey,
        String name,
        String description,
        DatasetPurpose purpose,
        DatasetStatus lifecycle,
        String descriptorStatus,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        ObjectNode reviewPolicy,
        ObjectNode coveragePolicy,
        ObjectNode metadata,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId
    ) {
        public CurrentDataset {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(descriptorVersionId, "descriptorVersionId");
            requireText(datasetKey, "datasetKey");
            requireText(name, "name");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(purpose, "purpose");
            Objects.requireNonNull(lifecycle, "lifecycle");
            requireText(descriptorStatus, "descriptorStatus");
            requireText(subjectType, "subjectType");
            if (adapterVersion < 1) {
                throw new IllegalArgumentException("adapterVersion must be positive");
            }
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            reviewPolicy = copy(reviewPolicy, "reviewPolicy");
            coveragePolicy = copy(coveragePolicy, "coveragePolicy");
            metadata = copy(metadata, "metadata");
            if (currentRevision < 1) {
                throw new IllegalArgumentException("currentRevision must be positive");
            }
        }
    }

    record CurrentItem(
        UUID itemId,
        UUID itemVersionId,
        long itemRevision,
        String itemKey,
        ObjectNode input,
        ObjectNode expectedResult,
        ObjectNode metadata,
        String inputSha256,
        String oracleSha256,
        ItemReviewFacts reviewFacts,
        ItemLifecycle lifecycle,
        String sourceType
    ) {
        public CurrentItem {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            if (itemRevision < 1) {
                throw new IllegalArgumentException("itemRevision must be positive");
            }
            requireText(itemKey, "itemKey");
            input = copy(input, "input");
            expectedResult = copy(expectedResult, "expectedResult");
            metadata = copy(metadata, "metadata");
            requireHash(inputSha256, "inputSha256");
            requireHash(oracleSha256, "oracleSha256");
            Objects.requireNonNull(reviewFacts, "reviewFacts");
            Objects.requireNonNull(lifecycle, "lifecycle");
            requireText(sourceType, "sourceType");
        }
    }

    record ItemReviewFacts(
        LabelStatus labelStatus,
        ReviewState reviewState,
        AdjudicationState adjudicationState,
        String labeledBy,
        Instant labeledAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewReasonCode,
        String adjudicatedBy,
        Instant adjudicatedAt,
        String adjudicationReasonCode
    ) {
        public ItemReviewFacts {
            Objects.requireNonNull(labelStatus, "labelStatus");
            Objects.requireNonNull(reviewState, "reviewState");
            Objects.requireNonNull(adjudicationState, "adjudicationState");
            actorTimePair(labeledBy, labeledAt, "labeled");
            actorTimePair(reviewedBy, reviewedAt, "reviewed");
            actorTimePair(adjudicatedBy, adjudicatedAt, "adjudicated");
            reasonCode(reviewReasonCode, "reviewReasonCode");
            reasonCode(adjudicationReasonCode, "adjudicationReasonCode");
        }

        public static ItemReviewFacts initial(
            LabelStatus labelStatus,
            String actor,
            Instant occurredAt
        ) {
            Objects.requireNonNull(labelStatus, "labelStatus");
            if (labelStatus == LabelStatus.LABELED) {
                return new ItemReviewFacts(
                    LabelStatus.LABELED,
                    ReviewState.PENDING,
                    AdjudicationState.NOT_REQUIRED,
                    actor,
                    occurredAt,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
                );
            }
            if (labelStatus == LabelStatus.UNLABELED) {
                return new ItemReviewFacts(
                    LabelStatus.UNLABELED,
                    ReviewState.PENDING,
                    AdjudicationState.NOT_REQUIRED,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
                );
            }
            throw new IllegalArgumentException(
                "PUSH_DATASET_INITIAL_LABEL_STATE_INVALID"
            );
        }
    }

    record CreateDatasetCommand(
        UUID projectId,
        UUID datasetId,
        UUID descriptorVersionId,
        String datasetKey,
        String name,
        String description,
        DatasetPurpose purpose,
        VersionedSubjectSchema subject,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId,
        String actor,
        Instant occurredAt
    ) {
        public CreateDatasetCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(descriptorVersionId, "descriptorVersionId");
            requireText(datasetKey, "datasetKey");
            requireText(name, "name");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(purpose, "purpose");
            Objects.requireNonNull(subject, "subject");
            requireText(actor, "actor");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record DescriptorRevisionCommand(
        CurrentDataset before,
        UUID descriptorVersionId,
        long revision,
        String name,
        String description,
        DatasetStatus lifecycle,
        String changeType,
        String actor,
        Instant occurredAt
    ) {
        public DescriptorRevisionCommand {
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(descriptorVersionId, "descriptorVersionId");
            requireText(name, "name");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(lifecycle, "lifecycle");
            requireText(changeType, "changeType");
            requireText(actor, "actor");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (revision <= before.currentRevision()) {
                throw new IllegalArgumentException("revision must be a successor");
            }
        }
    }

    record CreateItemCommand(
        CurrentDataset dataset,
        UUID itemId,
        UUID itemVersionId,
        String itemKey,
        long revision,
        ObjectNode input,
        ObjectNode expectedResult,
        String inputSha256,
        String oracleSha256,
        LabelStatus labelStatus,
        String sourceType,
        String actor,
        Instant occurredAt
    ) {
        public CreateItemCommand {
            Objects.requireNonNull(dataset, "dataset");
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            requireText(itemKey, "itemKey");
            input = copy(input, "input");
            expectedResult = copy(expectedResult, "expectedResult");
            requireHash(inputSha256, "inputSha256");
            requireHash(oracleSha256, "oracleSha256");
            Objects.requireNonNull(labelStatus, "labelStatus");
            requireText(sourceType, "sourceType");
            requireText(actor, "actor");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (revision <= dataset.currentRevision()) {
                throw new IllegalArgumentException("revision must be a successor");
            }
        }
    }

    record ItemRevisionCommand(
        CurrentDataset dataset,
        CurrentItem before,
        UUID itemVersionId,
        long revision,
        ObjectNode input,
        ObjectNode expectedResult,
        String inputSha256,
        String oracleSha256,
        ItemReviewFacts reviewFacts,
        ItemLifecycle lifecycle,
        String changeType,
        String actor,
        Instant occurredAt
    ) {
        public ItemRevisionCommand {
            Objects.requireNonNull(dataset, "dataset");
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            input = copy(input, "input");
            expectedResult = copy(expectedResult, "expectedResult");
            requireHash(inputSha256, "inputSha256");
            requireHash(oracleSha256, "oracleSha256");
            Objects.requireNonNull(reviewFacts, "reviewFacts");
            Objects.requireNonNull(lifecycle, "lifecycle");
            requireText(changeType, "changeType");
            requireText(actor, "actor");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (revision <= dataset.currentRevision()) {
                throw new IllegalArgumentException("revision must be a successor");
            }
        }
    }

    record DependencySummary(
        boolean readyManifest,
        boolean executionHistory,
        boolean transferHistory
    ) {
        public boolean inUse() {
            return readyManifest || executionHistory || transferHistory;
        }
    }

    private static ObjectNode copy(ObjectNode value, String name) {
        return Objects.requireNonNull(value, name).deepCopy();
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    private static void requireHash(String value, String name) {
        requireText(value, name);
        if (!value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be a SHA-256 hex digest");
        }
    }

    private static void actorTimePair(
        String actor,
        Instant occurredAt,
        String name
    ) {
        if (actor == null && occurredAt == null) {
            return;
        }
        requireText(actor, name + "By");
        Objects.requireNonNull(occurredAt, name + "At");
    }

    private static void reasonCode(String value, String name) {
        if (value != null && !value.matches("[A-Z][A-Z0-9_]{0,119}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_" + name.toUpperCase() + "_INVALID"
            );
        }
    }
}
