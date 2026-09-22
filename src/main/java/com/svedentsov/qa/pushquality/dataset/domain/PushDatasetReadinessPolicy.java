package com.svedentsov.qa.pushquality.dataset.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Server-owned lifecycle, review and readiness rules for the P1 temporal
 * aggregate. The policy contains only coordinates, states and hashes; neither
 * input nor oracle values are accepted into a ready-manifest decision.
 */
public final class PushDatasetReadinessPolicy {

    public static final int MAX_READINESS_GAPS = 100;

    private PushDatasetReadinessPolicy() {
    }

    public enum DatasetPurpose {
        REGRESSION,
        CALIBRATION,
        HELD_OUT
    }

    public enum ItemLifecycle {
        ACTIVE,
        ARCHIVED,
        DELETED
    }

    public enum LabelStatus {
        UNLABELED,
        LABELED,
        REVIEWED,
        ADJUDICATED
    }

    public enum ReviewState {
        PENDING,
        APPROVED,
        RETURNED,
        CONFLICT
    }

    public enum AdjudicationState {
        NOT_REQUIRED,
        PENDING,
        RESOLVED
    }

    public enum ReviewDecision {
        APPROVE,
        RETURN,
        CONFLICT
    }

    public record ReviewPolicy(
        boolean dualReview,
        Set<String> requiredCoverageSlices,
        Map<String, NotApplicableCoverage> notApplicableCoverage
    ) {
        public ReviewPolicy {
            requiredCoverageSlices = Set.copyOf(Objects.requireNonNull(
                requiredCoverageSlices,
                "requiredCoverageSlices"
            ));
            for (String slice : requiredCoverageSlices) {
                coverageSlice(slice);
            }
            Objects.requireNonNull(
                notApplicableCoverage,
                "notApplicableCoverage"
            );
            for (Map.Entry<String, NotApplicableCoverage> entry
                    : notApplicableCoverage.entrySet()) {
                coverageSlice(entry.getKey());
                NotApplicableCoverage exception = Objects.requireNonNull(
                    entry.getValue(),
                    "notApplicableCoverage.value"
                );
                if (!requiredCoverageSlices.contains(entry.getKey())
                    || !entry.getKey().equals(exception.sliceId())) {
                    throw new IllegalArgumentException(
                        "PUSH_DATASET_COVERAGE_NOT_APPLICABLE_INVALID"
                    );
                }
            }
            notApplicableCoverage = Map.copyOf(notApplicableCoverage);
        }

        public boolean requiresDualReview(DatasetPurpose purpose) {
            return purpose == DatasetPurpose.HELD_OUT || dualReview;
        }
    }

    /**
     * Immutable, server-owned exception for a declared coverage bucket. It is
     * deliberately limited to safe coordinates rather than any item, oracle or
     * free-form evidence value.
     */
    public record NotApplicableCoverage(
        String sliceId,
        String reasonCode,
        String acceptedBy,
        Instant acceptedAt
    ) {
        public NotApplicableCoverage {
            coverageSlice(sliceId);
            coverageSlice(reasonCode);
            requireActor(acceptedBy, "acceptedBy");
            Objects.requireNonNull(acceptedAt, "acceptedAt");
        }
    }

    /**
     * Safe, versioned item facts that participate in review/readiness and
     * manifest construction. Content itself remains in the temporal row.
     */
    public record ItemState(
        UUID itemId,
        UUID itemVersionId,
        long itemRevision,
        ItemLifecycle lifecycle,
        LabelStatus labelStatus,
        ReviewState reviewState,
        AdjudicationState adjudicationState,
        String labeledBy,
        String reviewedBy,
        String adjudicatedBy,
        boolean schemaValid,
        boolean referenceValid,
        boolean duplicateKeyResolved,
        boolean targetOracleExact,
        Set<String> coverageSlices,
        String inputSha256,
        String oracleSha256,
        String coverageSliceFingerprint
    ) {
        public ItemState {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            if (itemRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_ITEM_REVISION_INVALID"
                );
            }
            Objects.requireNonNull(lifecycle, "lifecycle");
            Objects.requireNonNull(labelStatus, "labelStatus");
            Objects.requireNonNull(reviewState, "reviewState");
            Objects.requireNonNull(adjudicationState, "adjudicationState");
            coverageSlices = Set.copyOf(Objects.requireNonNull(
                coverageSlices,
                "coverageSlices"
            ));
            if (coverageSlices.stream().anyMatch(
                value -> value == null || value.isBlank()
            )) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_COVERAGE_SLICE_INVALID"
                );
            }
            hash(inputSha256, "inputSha256");
            hash(oracleSha256, "oracleSha256");
            hash(coverageSliceFingerprint, "coverageSliceFingerprint");
        }

        public boolean isFinal() {
            return labelStatus == LabelStatus.REVIEWED
                || labelStatus == LabelStatus.ADJUDICATED;
        }
    }

    public record ReadinessGap(UUID itemId, String code) {
        public ReadinessGap {
            Objects.requireNonNull(code, "code");
        }
    }

    public record ReadinessReport(
        int activeItemCount,
        int finalItemCount,
        List<ReadinessGap> gaps
    ) {
        public ReadinessReport {
            if (activeItemCount < 0 || finalItemCount < 0
                || finalItemCount > activeItemCount) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READINESS_COUNTS_INVALID"
                );
            }
            gaps = List.copyOf(Objects.requireNonNull(gaps, "gaps"));
            if (gaps.size() > MAX_READINESS_GAPS) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READINESS_GAPS_UNBOUNDED"
                );
            }
        }

        public boolean ready() {
            return gaps.isEmpty();
        }
    }

    public static ItemState label(ItemState item, String actor) {
        requireActive(item);
        requireActor(actor, "actor");
        if (item.labelStatus() != LabelStatus.UNLABELED
            && !(item.labelStatus() == LabelStatus.LABELED
                && item.reviewState() == ReviewState.RETURNED)) {
            throw invalidTransition();
        }
        return copy(
            item,
            LabelStatus.LABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            actor,
            null,
            null
        );
    }

    public static ItemState review(
        ItemState item,
        ReviewDecision decision,
        String actor,
        ReviewPolicy policy,
        DatasetPurpose purpose
    ) {
        requireActive(item);
        Objects.requireNonNull(decision, "decision");
        requireActor(actor, "actor");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(purpose, "purpose");
        if (item.labelStatus() != LabelStatus.LABELED
            || item.labeledBy() == null) {
            throw invalidTransition();
        }
        if (policy.requiresDualReview(purpose)
            && actor.equals(item.labeledBy())) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_DUAL_REVIEW_ACTOR_CONFLICT"
            );
        }
        return switch (decision) {
            case APPROVE -> copy(
                item,
                LabelStatus.REVIEWED,
                ReviewState.APPROVED,
                AdjudicationState.NOT_REQUIRED,
                item.labeledBy(),
                actor,
                null
            );
            case RETURN -> copy(
                item,
                LabelStatus.LABELED,
                ReviewState.RETURNED,
                AdjudicationState.NOT_REQUIRED,
                item.labeledBy(),
                actor,
                null
            );
            case CONFLICT -> copy(
                item,
                LabelStatus.LABELED,
                ReviewState.CONFLICT,
                AdjudicationState.PENDING,
                item.labeledBy(),
                actor,
                null
            );
        };
    }

    public static ItemState adjudicate(
        ItemState item,
        String actor,
        ReviewPolicy policy,
        DatasetPurpose purpose
    ) {
        requireActive(item);
        requireActor(actor, "actor");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(purpose, "purpose");
        if (item.reviewState() != ReviewState.CONFLICT
            || item.adjudicationState() != AdjudicationState.PENDING
            || item.labeledBy() == null
            || item.reviewedBy() == null) {
            throw invalidTransition();
        }
        if (policy.requiresDualReview(purpose)
            && (actor.equals(item.labeledBy())
                || actor.equals(item.reviewedBy()))) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_DUAL_ADJUDICATION_ACTOR_CONFLICT"
            );
        }
        return copy(
            item,
            LabelStatus.ADJUDICATED,
            ReviewState.CONFLICT,
            AdjudicationState.RESOLVED,
            item.labeledBy(),
            item.reviewedBy(),
            actor
        );
    }

    public static ItemState archive(ItemState item) {
        Objects.requireNonNull(item, "item");
        if (item.lifecycle() != ItemLifecycle.ACTIVE) {
            throw invalidTransition();
        }
        return lifecycle(item, ItemLifecycle.ARCHIVED);
    }

    public static ItemState restore(ItemState item) {
        Objects.requireNonNull(item, "item");
        if (item.lifecycle() != ItemLifecycle.ARCHIVED) {
            throw invalidTransition();
        }
        return lifecycle(item, ItemLifecycle.ACTIVE);
    }

    public static ItemState delete(ItemState item) {
        Objects.requireNonNull(item, "item");
        if (item.lifecycle() == ItemLifecycle.DELETED) {
            throw invalidTransition();
        }
        return lifecycle(item, ItemLifecycle.DELETED);
    }

    public static ReadinessReport preflight(
        DatasetPurpose purpose,
        ReviewPolicy policy,
        List<ItemState> items
    ) {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(policy, "policy");
        List<ItemState> active = List.copyOf(Objects.requireNonNull(
            items,
            "items"
        )).stream()
            .filter(item -> item.lifecycle() == ItemLifecycle.ACTIVE)
            .sorted(Comparator.comparing(item -> item.itemId().toString()))
            .toList();
        List<ReadinessGap> gaps = new ArrayList<>();
        int finalCount = 0;
        Set<String> finalCoverage = new java.util.HashSet<>();
        for (ItemState item : active) {
            addItemGaps(purpose, policy, item, gaps);
            if (item.isFinal() && finalStateValid(item)) {
                finalCount++;
                finalCoverage.addAll(item.coverageSlices());
            }
        }
        policy.requiredCoverageSlices().stream()
            .sorted()
            .forEach(slice -> {
                boolean covered = finalCoverage.contains(slice);
                boolean acceptedNotApplicable = policy
                    .notApplicableCoverage()
                    .containsKey(slice);
                if (covered && acceptedNotApplicable) {
                    add(
                        gaps,
                        new ReadinessGap(
                            null,
                            "PUSH_DATASET_COVERAGE_NOT_APPLICABLE_CONFLICT:"
                                + slice
                        )
                    );
                } else if (!covered && !acceptedNotApplicable) {
                    add(
                        gaps,
                        new ReadinessGap(
                            null,
                            "PUSH_DATASET_COVERAGE_SLICE_MISSING:" + slice
                        )
                    );
                }
            });
        gaps.sort(Comparator
            .comparing(
                ReadinessGap::itemId,
                Comparator.nullsLast(Comparator.comparing(UUID::toString))
            )
            .thenComparing(ReadinessGap::code));
        return new ReadinessReport(
            active.size(),
            finalCount,
            gaps.size() > MAX_READINESS_GAPS
                ? gaps.subList(0, MAX_READINESS_GAPS)
                : gaps
        );
    }

    private static void addItemGaps(
        DatasetPurpose purpose,
        ReviewPolicy policy,
        ItemState item,
        List<ReadinessGap> gaps
    ) {
        if (!item.schemaValid()) {
            add(gaps, gap(item, "PUSH_DATASET_ITEM_SCHEMA_INVALID"));
        }
        if (!item.referenceValid()) {
            add(gaps, gap(item, "PUSH_DATASET_REFERENCE_INVALID"));
        }
        if (!item.duplicateKeyResolved()) {
            add(gaps, gap(item, "PUSH_DATASET_DUPLICATE_ITEM_KEY"));
        }
        if (purpose == DatasetPurpose.HELD_OUT && !item.targetOracleExact()) {
            add(gaps, gap(item, "PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH"));
        }
        if (!item.isFinal()) {
            add(gaps, gap(item, "PUSH_DATASET_FINAL_LABEL_REQUIRED"));
            return;
        }
        if (!finalStateValid(item)) {
            add(gaps, gap(item, "PUSH_DATASET_REVIEW_STATE_INVALID"));
        }
        if (item.reviewState() == ReviewState.CONFLICT
            && item.adjudicationState() != AdjudicationState.RESOLVED) {
            add(gaps, gap(item, "PUSH_DATASET_ADJUDICATION_REQUIRED"));
        }
        if (policy.requiresDualReview(purpose)
            && !separateReviewActors(item)) {
            add(gaps, gap(item, "PUSH_DATASET_DUAL_REVIEW_ACTOR_CONFLICT"));
        }
    }

    private static boolean finalStateValid(ItemState item) {
        return item.labelStatus() == LabelStatus.REVIEWED
                && item.reviewState() == ReviewState.APPROVED
                && item.adjudicationState() == AdjudicationState.NOT_REQUIRED
            || item.labelStatus() == LabelStatus.ADJUDICATED
                && item.reviewState() == ReviewState.CONFLICT
                && item.adjudicationState() == AdjudicationState.RESOLVED;
    }

    private static boolean separateReviewActors(ItemState item) {
        if (item.labeledBy() == null || item.reviewedBy() == null
            || item.labeledBy().equals(item.reviewedBy())) {
            return false;
        }
        return item.labelStatus() != LabelStatus.ADJUDICATED
            || item.adjudicatedBy() != null
                && !item.adjudicatedBy().equals(item.labeledBy())
                && !item.adjudicatedBy().equals(item.reviewedBy());
    }

    private static void add(List<ReadinessGap> gaps, ReadinessGap gap) {
        if (gaps.size() < MAX_READINESS_GAPS) {
            gaps.add(gap);
        }
    }

    private static ReadinessGap gap(ItemState item, String code) {
        return new ReadinessGap(item.itemId(), code);
    }

    private static ItemState lifecycle(
        ItemState item,
        ItemLifecycle lifecycle
    ) {
        return new ItemState(
            item.itemId(),
            item.itemVersionId(),
            item.itemRevision(),
            lifecycle,
            item.labelStatus(),
            item.reviewState(),
            item.adjudicationState(),
            item.labeledBy(),
            item.reviewedBy(),
            item.adjudicatedBy(),
            item.schemaValid(),
            item.referenceValid(),
            item.duplicateKeyResolved(),
            item.targetOracleExact(),
            item.coverageSlices(),
            item.inputSha256(),
            item.oracleSha256(),
            item.coverageSliceFingerprint()
        );
    }

    private static ItemState copy(
        ItemState item,
        LabelStatus labelStatus,
        ReviewState reviewState,
        AdjudicationState adjudicationState,
        String labeledBy,
        String reviewedBy,
        String adjudicatedBy
    ) {
        return new ItemState(
            item.itemId(),
            item.itemVersionId(),
            item.itemRevision(),
            item.lifecycle(),
            labelStatus,
            reviewState,
            adjudicationState,
            labeledBy,
            reviewedBy,
            adjudicatedBy,
            item.schemaValid(),
            item.referenceValid(),
            item.duplicateKeyResolved(),
            item.targetOracleExact(),
            item.coverageSlices(),
            item.inputSha256(),
            item.oracleSha256(),
            item.coverageSliceFingerprint()
        );
    }

    private static void requireActive(ItemState item) {
        Objects.requireNonNull(item, "item");
        if (item.lifecycle() != ItemLifecycle.ACTIVE) {
            throw invalidTransition();
        }
    }

    private static void requireActor(String actor, String field) {
        if (actor == null || actor.isBlank() || actor.length() > 255) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_" + field.toUpperCase() + "_REQUIRED"
            );
        }
    }

    private static void coverageSlice(String value) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{0,119}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_COVERAGE_SLICE_INVALID"
            );
        }
    }

    private static IllegalStateException invalidTransition() {
        return new IllegalStateException("PUSH_DATASET_ITEM_STATE_TRANSITION_INVALID");
    }

    private static void hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_" + field.toUpperCase() + "_INVALID"
            );
        }
    }
}
