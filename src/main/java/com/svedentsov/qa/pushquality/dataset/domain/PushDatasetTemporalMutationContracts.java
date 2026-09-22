package com.svedentsov.qa.pushquality.dataset.domain;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewDecision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Typed command inputs for the temporal dataset aggregate.
 *
 * <p>The {@link ObjectNode} patch documents intentionally retain the three
 * JSON states required by PATCH: an omitted member preserves a value, a JSON
 * null explicitly clears only a nullable member, and a non-null value replaces
 * that member. They are copied on entry so a caller cannot mutate a command
 * after it crosses the application boundary.</p>
 */
public final class PushDatasetTemporalMutationContracts {

    private PushDatasetTemporalMutationContracts() {
    }

    public record CreateDataset(
        String name,
        String description,
        DatasetPurpose purpose,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId
    ) {
        public CreateDataset {
            Objects.requireNonNull(purpose, "purpose");
        }
    }

    public record DatasetPatch(ObjectNode fields) {
        public DatasetPatch {
            fields = copy(fields, "fields");
        }
    }

    public record CreateItem(
        ObjectNode input,
        ObjectNode expectedResult,
        LabelStatus initialLabelStatus
    ) {
        public CreateItem {
            input = copy(input, "input");
            expectedResult = copy(expectedResult, "expectedResult");
        }
    }

    public record ItemPatch(ObjectNode fields) {
        public ItemPatch {
            fields = copy(fields, "fields");
        }
    }

    public record DatasetCommandResult(
        UUID datasetId,
        long revision,
        String etag,
        DatasetStatus lifecycle
    ) {
        public DatasetCommandResult {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(etag, "etag");
            Objects.requireNonNull(lifecycle, "lifecycle");
            if (revision < 1) {
                throw new IllegalArgumentException("revision must be positive");
            }
        }
    }

    public record ItemCommandResult(
        UUID datasetId,
        UUID itemId,
        long revision,
        String etag,
        ItemLifecycle lifecycle
    ) {
        public ItemCommandResult {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(etag, "etag");
            Objects.requireNonNull(lifecycle, "lifecycle");
            if (revision < 1) {
                throw new IllegalArgumentException("revision must be positive");
            }
        }
    }

    /**
     * A review decision carries only a machine-safe reason code. Narrative
     * review material is intentionally not part of the temporal item command.
     */
    public record ReviewItem(ReviewDecision decision, String reasonCode) {
        public ReviewItem {
            Objects.requireNonNull(decision, "decision");
        }
    }

    /** Adjudication records a required machine-safe decision reason. */
    public record AdjudicateItem(String reasonCode) {
    }

    /** Payload-free result of a label, review, or adjudication command. */
    public record ItemReviewCommandResult(
        UUID datasetId,
        UUID itemId,
        long revision,
        String etag,
        LabelStatus labelStatus,
        ReviewState reviewState,
        AdjudicationState adjudicationState
    ) {
        public ItemReviewCommandResult {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(etag, "etag");
            Objects.requireNonNull(labelStatus, "labelStatus");
            Objects.requireNonNull(reviewState, "reviewState");
            Objects.requireNonNull(adjudicationState, "adjudicationState");
            if (revision < 1) {
                throw new IllegalArgumentException("revision must be positive");
            }
        }
    }

    /**
     * Bounded safe readiness gap. It contains only IDs, policy codes and
     * counts; item input, oracle, review narrative and model traces are absent.
     */
    public record ReadinessGap(
        UUID itemId,
        String reasonCode,
        String sliceId,
        int requiredCount,
        int actualCount
    ) {
        public ReadinessGap {
            requireCode(reasonCode, "reasonCode");
            if (sliceId != null) {
                requireCode(sliceId, "sliceId");
            }
            if (requiredCount < 0 || actualCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READINESS_GAP_COUNT_INVALID"
                );
            }
        }
    }

    /** Payload-free, bounded readiness result for the exact current revision. */
    public record ReadinessPreflightResult(
        UUID datasetId,
        long revision,
        String etag,
        boolean ready,
        int activeItemCount,
        int finalItemCount,
        String reviewPolicyVersion,
        String coveragePolicyVersion,
        List<ReadinessGap> gaps
    ) {
        public ReadinessPreflightResult {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(etag, "etag");
            requireCode(reviewPolicyVersion, "reviewPolicyVersion");
            requireCode(coveragePolicyVersion, "coveragePolicyVersion");
            if (revision < 1 || activeItemCount < 0 || finalItemCount < 0
                || finalItemCount > activeItemCount) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READINESS_COUNTS_INVALID"
                );
            }
            gaps = List.copyOf(Objects.requireNonNull(gaps, "gaps"));
            if (gaps.size() > PushDatasetReadinessPolicy.MAX_READINESS_GAPS) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READINESS_GAPS_UNBOUNDED"
                );
            }
            if (ready != gaps.isEmpty()) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READINESS_RESULT_INVALID"
                );
            }
        }
    }

    /**
     * Payload-free result of publishing one exact immutable ready manifest.
     * The ETag still addresses the current dataset revision because publication
     * does not create an editable successor revision.
     */
    public record ReadyPublicationResult(
        UUID datasetId,
        UUID manifestId,
        long revision,
        String etag,
        String manifestSha256,
        int itemCount
    ) {
        public ReadyPublicationResult {
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(manifestId, "manifestId");
            if (revision < 1 || itemCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_PUBLICATION_COORDINATES_INVALID"
                );
            }
            if (etag == null || etag.isBlank()) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_PUBLICATION_ETAG_INVALID"
                );
            }
            if (manifestSha256 == null
                || !manifestSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_PUBLICATION_HASH_INVALID"
                );
            }
        }
    }

    private static ObjectNode copy(ObjectNode value, String name) {
        return Objects.requireNonNull(value, name).deepCopy();
    }

    private static void requireCode(String value, String name) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{0,119}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_" + name.toUpperCase() + "_INVALID"
            );
        }
    }
}
