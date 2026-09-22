package com.svedentsov.qa.pushquality.dataset.domain;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.NotApplicableCoverage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReadinessReport;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewDecision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetReadinessPolicyTest {

    private static final ReviewPolicy POLICY = new ReviewPolicy(
        false,
        Set.of("PASS"),
        Map.of()
    );

    @Test
    void heldOutDualReviewRequiresIndependentReviewAndAdjudication()
            throws Exception {
        ItemState labeled = PushDatasetReadinessPolicy.label(
            unlabeled(),
            "labeler"
        );

        assertThatThrownBy(() -> PushDatasetReadinessPolicy.review(
            labeled,
            ReviewDecision.APPROVE,
            "labeler",
            POLICY,
            DatasetPurpose.HELD_OUT
        )).hasMessage("PUSH_DATASET_DUAL_REVIEW_ACTOR_CONFLICT");

        ItemState conflicted = PushDatasetReadinessPolicy.review(
            labeled,
            ReviewDecision.CONFLICT,
            "reviewer",
            POLICY,
            DatasetPurpose.HELD_OUT
        );
        ReadinessReport pending = PushDatasetReadinessPolicy.preflight(
            DatasetPurpose.HELD_OUT,
            POLICY,
            List.of(conflicted)
        );
        assertThat(pending.ready()).isFalse();
        assertThat(pending.gaps())
            .extracting(gap -> gap.code())
            .contains("PUSH_DATASET_FINAL_LABEL_REQUIRED");

        assertThatThrownBy(() -> PushDatasetReadinessPolicy.adjudicate(
            conflicted,
            "reviewer",
            POLICY,
            DatasetPurpose.HELD_OUT
        )).hasMessage("PUSH_DATASET_DUAL_ADJUDICATION_ACTOR_CONFLICT");

        ItemState adjudicated = PushDatasetReadinessPolicy.adjudicate(
            conflicted,
            "adjudicator",
            POLICY,
            DatasetPurpose.HELD_OUT
        );
        assertThat(PushDatasetReadinessPolicy.preflight(
            DatasetPurpose.HELD_OUT,
            POLICY,
            List.of(adjudicated)
        ).ready()).isTrue();
    }

    @Test
    void preflightReportsOnlySafeStateAndCoverageGaps()
            throws Exception {
        ItemState invalid = new ItemState(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            ItemLifecycle.ACTIVE,
            LabelStatus.REVIEWED,
            ReviewState.APPROVED,
            AdjudicationState.NOT_REQUIRED,
            "same-actor",
            "same-actor",
            null,
            false,
            false,
            false,
            false,
            Set.of("NON_PASS"),
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64)
        );

        ReadinessReport report = PushDatasetReadinessPolicy.preflight(
            DatasetPurpose.HELD_OUT,
            POLICY,
            List.of(invalid)
        );

        assertThat(report.ready()).isFalse();
        assertThat(report.gaps())
            .extracting(gap -> gap.code())
            .contains(
                "PUSH_DATASET_ITEM_SCHEMA_INVALID",
                "PUSH_DATASET_REFERENCE_INVALID",
                "PUSH_DATASET_DUPLICATE_ITEM_KEY",
                "PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH",
                "PUSH_DATASET_DUAL_REVIEW_ACTOR_CONFLICT",
                "PUSH_DATASET_COVERAGE_SLICE_MISSING:PASS"
            );
        assertThat(report.gaps()).allSatisfy(gap -> {
            assertThat(gap.code()).doesNotContain("title", "body", "oracle");
        });
    }

    @Test
    void returnedLabelCanBeReworkedAndSubmittedForReviewAgain() {
        ItemState returned = PushDatasetReadinessPolicy.review(
            PushDatasetReadinessPolicy.label(unlabeled(), "labeler"),
            ReviewDecision.RETURN,
            "reviewer",
            POLICY,
            DatasetPurpose.REGRESSION
        );

        ItemState relabeled = PushDatasetReadinessPolicy.label(
            returned,
            "relabeler"
        );
        assertThat(relabeled.labelStatus()).isEqualTo(LabelStatus.LABELED);
        assertThat(relabeled.reviewState()).isEqualTo(ReviewState.PENDING);
        assertThat(relabeled.reviewedBy()).isNull();

        ItemState reviewed = PushDatasetReadinessPolicy.review(
            relabeled,
            ReviewDecision.APPROVE,
            "reviewer",
            POLICY,
            DatasetPurpose.REGRESSION
        );
        assertThat(PushDatasetReadinessPolicy.preflight(
            DatasetPurpose.REGRESSION,
            POLICY,
            List.of(reviewed)
        ).ready()).isTrue();
    }

    @Test
    void immutableNotApplicableCoverageCannotMaskAnActuallyCoveredSlice() {
        ReviewPolicy policy = new ReviewPolicy(
            false,
            Set.of("PASS"),
            Map.of(
                "PASS",
                new NotApplicableCoverage(
                    "PASS",
                    "NO_APPLICABLE_CASE",
                    "test-lead",
                    Instant.parse("2026-09-23T00:00:00Z")
                )
            )
        );

        assertThat(PushDatasetReadinessPolicy.preflight(
            DatasetPurpose.REGRESSION,
            policy,
            List.of()
        ).ready()).isTrue();
        assertThat(PushDatasetReadinessPolicy.preflight(
            DatasetPurpose.REGRESSION,
            policy,
            List.of(reviewed())
        ).gaps())
            .extracting(gap -> gap.code())
            .contains("PUSH_DATASET_COVERAGE_NOT_APPLICABLE_CONFLICT:PASS");
    }

    @Test
    void archiveAndRestoreAreExplicitLifecycleTransitions() throws Exception {
        ItemState archived = PushDatasetReadinessPolicy.archive(unlabeled());

        assertThat(archived.lifecycle()).isEqualTo(ItemLifecycle.ARCHIVED);
        assertThat(PushDatasetReadinessPolicy.restore(archived).lifecycle())
            .isEqualTo(ItemLifecycle.ACTIVE);
        assertThatThrownBy(() -> PushDatasetReadinessPolicy.restore(unlabeled()))
            .hasMessage("PUSH_DATASET_ITEM_STATE_TRANSITION_INVALID");
    }

    private static ItemState unlabeled() {
        return new ItemState(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            ItemLifecycle.ACTIVE,
            LabelStatus.UNLABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            null,
            null,
            null,
            true,
            true,
            true,
            true,
            Set.of("PASS"),
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64)
        );
    }

    private static ItemState reviewed() {
        return new ItemState(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            ItemLifecycle.ACTIVE,
            LabelStatus.REVIEWED,
            ReviewState.APPROVED,
            AdjudicationState.NOT_REQUIRED,
            "labeler",
            "reviewer",
            null,
            true,
            true,
            true,
            true,
            Set.of("PASS"),
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64)
        );
    }
}
