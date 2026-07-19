package com.svedentsov.qa.orchestration.durability;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueueReconciliationResultTest {

    @Test
    void dispositionActionMatrixIsExhaustive() {
        for (QueueReconciliationResult.Disposition disposition
                : QueueReconciliationResult.Disposition.values()) {
            for (QueueReconciliationResult.Action action : QueueReconciliationResult.Action.values()) {
                boolean expectedValid = compatible(disposition, action);
                List<String> evidence = disposition == QueueReconciliationResult.Disposition.CONSISTENT
                        ? List.of()
                        : List.of("audit-event-1");
                boolean idempotencyProof = action.requiresIdempotencyProof();
                boolean currentFenceProof = action.requiresCurrentFenceProof();
                Runnable construction = () -> new QueueReconciliationResult(
                        disposition,
                        action,
                        "RECONCILED",
                        evidence,
                        idempotencyProof,
                        currentFenceProof);
                if (expectedValid) {
                    assertThatCode(construction::run)
                            .as("%s / %s", disposition, action)
                            .doesNotThrowAnyException();
                } else {
                    assertThatThrownBy(construction::run)
                            .as("%s / %s", disposition, action)
                            .isInstanceOf(IllegalArgumentException.class);
                }
            }
        }
    }

    @Test
    void automaticEffectRetryRequiresBothIdempotencyAndCurrentFenceProof() {
        for (boolean idempotencyProven : List.of(false, true)) {
            for (boolean currentFenceProven : List.of(false, true)) {
                Runnable construction = () -> new QueueReconciliationResult(
                        QueueReconciliationResult.Disposition.RETRY_REQUIRED,
                        QueueReconciliationResult.Action.RETRY_IDEMPOTENT_EFFECT,
                        "EFFECT_NOT_OBSERVED",
                        List.of("status-reconciliation-1"),
                        idempotencyProven,
                        currentFenceProven);
                if (idempotencyProven && currentFenceProven) {
                    assertThatCode(construction::run).doesNotThrowAnyException();
                    assertThat(new QueueReconciliationResult(
                            QueueReconciliationResult.Disposition.RETRY_REQUIRED,
                            QueueReconciliationResult.Action.RETRY_IDEMPOTENT_EFFECT,
                            "EFFECT_NOT_OBSERVED",
                            List.of("status-reconciliation-1"),
                            true,
                            true).permitsAutomaticSideEffect()).isTrue();
                } else {
                    assertThatThrownBy(construction::run)
                            .isInstanceOf(IllegalArgumentException.class);
                }
            }
        }
    }

    @Test
    void stateRepairsRequireCurrentFenceAndReceiptReplayRequiresIdempotencyProof() {
        assertThatThrownBy(() -> new QueueReconciliationResult(
                QueueReconciliationResult.Disposition.REPAIRED,
                QueueReconciliationResult.Action.REQUEUE_EXPIRED_CLAIM,
                "LEASE_EXPIRED",
                List.of("lease-snapshot-1"),
                false,
                false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fencing proof");
        assertThatThrownBy(() -> new QueueReconciliationResult(
                QueueReconciliationResult.Disposition.REPAIRED,
                QueueReconciliationResult.Action.REPLAY_RECORDED_RECEIPT,
                "RECEIPT_FOUND",
                List.of("receipt-1"),
                false,
                false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("idempotency proof");
    }

    @Test
    void nonConsistentResultsAreAuditedAndNeverDefaultToSuccess() {
        QueueReconciliationResult consistent = QueueReconciliationResult.consistent();
        QueueReconciliationResult manual = QueueReconciliationResult.manualReview(
                "AMBIGUOUS_EFFECT",
                List.of("provider-status-unknown"));
        QueueReconciliationResult integrity = QueueReconciliationResult.integrityFailure(
                "MISSING_RECEIPT",
                List.of("outbox-event-1"));

        assertThat(consistent.auditRequired()).isFalse();
        assertThat(consistent.action()).isEqualTo(QueueReconciliationResult.Action.NONE);
        assertThat(manual.auditRequired()).isTrue();
        assertThat(manual.action())
                .isEqualTo(QueueReconciliationResult.Action.BLOCK_FOR_MANUAL_REVIEW);
        assertThat(integrity.auditRequired()).isTrue();
        assertThat(integrity.action())
                .isEqualTo(QueueReconciliationResult.Action.BLOCK_FOR_MANUAL_REVIEW);
        assertThat(manual.permitsAutomaticSideEffect()).isFalse();
        assertThat(integrity.permitsAutomaticSideEffect()).isFalse();
    }

    @Test
    void auditEvidenceIsRequiredUniqueAndImmutable() {
        assertThatThrownBy(() -> QueueReconciliationResult.manualReview(
                "AMBIGUOUS",
                List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidence");
        assertThatThrownBy(() -> QueueReconciliationResult.manualReview(
                "AMBIGUOUS",
                List.of("same", "same")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicates");

        QueueReconciliationResult result = QueueReconciliationResult.manualReview(
                "AMBIGUOUS",
                List.of("evidence-1"));
        assertThatThrownBy(() -> result.evidenceReferences().add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private boolean compatible(
            QueueReconciliationResult.Disposition disposition,
            QueueReconciliationResult.Action action
    ) {
        return switch (disposition) {
            case CONSISTENT -> action == QueueReconciliationResult.Action.NONE;
            case REPAIRED -> action == QueueReconciliationResult.Action.REQUEUE_EXPIRED_CLAIM
                    || action == QueueReconciliationResult.Action.RELEASE_TERMINAL_LEASE
                    || action == QueueReconciliationResult.Action.REPLAY_RECORDED_RECEIPT;
            case RETRY_REQUIRED -> action == QueueReconciliationResult.Action.RETRY_IDEMPOTENT_EFFECT;
            case MANUAL_REVIEW, INTEGRITY_FAILURE ->
                    action == QueueReconciliationResult.Action.BLOCK_FOR_MANUAL_REVIEW;
        };
    }
}
