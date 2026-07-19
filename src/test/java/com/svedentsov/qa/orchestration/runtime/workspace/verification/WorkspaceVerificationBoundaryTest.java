package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceVerificationBoundaryTest {

    private static final Instant NOW = Instant.parse("2026-07-14T12:00:00Z");

    @Test
    void defectPolicyEvaluatesEveryStatePairAndEvidenceCombination() {
        DefectTransitionPolicy policy = new DefectTransitionPolicy();
        assertThatNullPointerException().isThrownBy(() ->
                policy.evaluate(null, DefectStatus.READY, null));
        assertThatNullPointerException().isThrownBy(() ->
                policy.evaluate(DefectStatus.UNKNOWN, null, null));

        List<VerificationTransitionContext> contexts = List.of(
                VerificationTransitionContext.none(),
                VerificationTransitionContext.manual(),
                VerificationTransitionContext.verified(),
                VerificationTransitionContext.verifiedRetest(),
                new VerificationTransitionContext(false, false, false, true, false),
                new VerificationTransitionContext(true, false, false, false, true),
                new VerificationTransitionContext(true, false, true, true, false),
                new VerificationTransitionContext(true, true, false, true, false),
                new VerificationTransitionContext(true, true, true, false, false)
        );
        for (DefectStatus from : DefectStatus.values()) {
            for (DefectStatus to : DefectStatus.values()) {
                assertThat(policy.evaluate(from, to, null)).isNotNull();
                for (VerificationTransitionContext context : contexts) {
                    TransitionDecision decision = policy.evaluate(from, to, context);
                    assertThat(decision.reasonCode()).isNotBlank();
                    if (from == to) {
                        assertThat(decision.allowed()).isTrue();
                        assertThat(decision.reasonCode()).isEqualTo("IDEMPOTENT_REPLAY");
                    }
                }
            }
        }
    }

    @Test
    void transitionAndStatusContractsExposeDefaultsTerminalityAndEnforcement() {
        assertThat(new TransitionDecision(true, null).reasonCode())
                .isEqualTo("TRANSITION_ALLOWED");
        assertThat(new TransitionDecision(false, " ").reasonCode())
                .isEqualTo("TRANSITION_FORBIDDEN");
        assertThat(TransitionDecision.allow(" allowed ").reasonCode()).isEqualTo("allowed");
    }

    @Test
    void deniedTransitionThrowsStableWorkspaceException() {
        assertThatThrownBy(() -> TransitionDecision.deny("DENIED").requireAllowed())
                .isInstanceOf(WorkspaceVerificationException.class)
                .hasMessageContaining("DENIED");
        TransitionDecision.allow("ALLOWED").requireAllowed();

        for (VerificationStatus status : VerificationStatus.values()) {
            boolean expected = switch (status) {
                case PASSED, FAILED, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> true;
                case UNKNOWN, READY, RUNNING -> false;
            };
            assertThat(status.terminal()).isEqualTo(expected);
        }
        for (DefectStatus status : DefectStatus.values()) {
            boolean expected = switch (status) {
                case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED, CLOSED -> true;
                default -> false;
            };
            assertThat(status.terminal()).isEqualTo(expected);
        }
        assertThat(EvidenceOrigin.EXECUTION_RECEIPT.manual()).isFalse();
        assertThat(EvidenceOrigin.MANUAL_NOTE.manual()).isTrue();
        assertThat(EvidenceOrigin.MANUAL_OBSERVATION.manual()).isTrue();
        assertThat(EvidenceOrigin.LEGACY_UNVERIFIED.manual()).isTrue();
    }

    @Test
    void verificationPrimitivesNormalizeAndRejectEveryMalformedValue() {
        UUID id = UUID.randomUUID();
        assertThat(VerificationContracts.uuid(id, "id")).isEqualTo(id);
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.uuid(null, "id"));
        assertThat(VerificationContracts.text(" value ", "text", 10)).isEqualTo("value");
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.text(null, "text", 10));
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.text(" ", "text", 10));
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.text("x".repeat(11), "text", 10));
        assertThat(VerificationContracts.token("worker-1", "workerId")).isEqualTo("worker-1");
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.token("invalid token", "workerId"));
        assertThat(VerificationContracts.hash("A".repeat(64), "hash"))
                .isEqualTo("a".repeat(64));
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.hash("invalid", "hash"));
        assertThat(VerificationContracts.instant(NOW, "instant")).isEqualTo(NOW);
        assertThatIllegalArgumentException().isThrownBy(() ->
                VerificationContracts.instant(null, "instant"));
        assertThat(VerificationContracts.version(0)).isZero();
        assertThatIllegalArgumentException().isThrownBy(() -> VerificationContracts.version(-1));
    }

    @Test
    void evidenceReceiptRequiresCompleteVerifiedExecutionLineage() {
        EvidenceReceipt verified = receipt(
                EvidenceOrigin.EXECUTION_RECEIPT,
                EvidenceIntegrity.VERIFIED,
                1,
                UUID.randomUUID(),
                "b".repeat(64),
                NOW
        );
        assertThat(verified.verified()).isTrue();
        assertThat(verified.contentHash()).isEqualTo("a".repeat(64));

        assertThatIllegalArgumentException().isThrownBy(() -> receipt(
                EvidenceOrigin.EXECUTION_RECEIPT,
                EvidenceIntegrity.VERIFIED,
                -1,
                UUID.randomUUID(),
                "b".repeat(64),
                NOW
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> receipt(
                EvidenceOrigin.MANUAL_NOTE,
                EvidenceIntegrity.VERIFIED,
                1,
                UUID.randomUUID(),
                "b".repeat(64),
                NOW
        ));
        assertThatIllegalArgumentException().isThrownBy(() -> receipt(
                EvidenceOrigin.EXECUTION_RECEIPT,
                EvidenceIntegrity.MANUAL_UNVERIFIED,
                0,
                null,
                null,
                null
        ));

        EvidenceReceipt manual = receipt(
                EvidenceOrigin.MANUAL_OBSERVATION,
                EvidenceIntegrity.MANUAL_UNVERIFIED,
                0,
                null,
                null,
                null
        );
        assertThat(manual.verified()).isFalse();
        EvidenceReceipt legacy = receipt(
                EvidenceOrigin.LEGACY_UNVERIFIED,
                EvidenceIntegrity.LEGACY_UNVERIFIED,
                0,
                null,
                null,
                null
        );
        assertThat(legacy.verified()).isFalse();
    }

    @Test
    void verifiedReceiptRejectsEachMissingRequiredCoordinate() {
        UUID id = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID executionReceiptId = UUID.randomUUID();
        String hash = "a".repeat(64);

        List<Runnable> invalid = List.of(
                () -> new EvidenceReceipt(null, workspaceId, runId, stepId, taskId, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, null, runId, stepId, taskId, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, null, stepId, taskId, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, runId, null, taskId, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, runId, stepId, null, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, runId, stepId, taskId, " ", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, runId, stepId, taskId, "worker", 1,
                        null, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, runId, stepId, taskId, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, null, NOW, NOW, NOW),
                () -> new EvidenceReceipt(id, workspaceId, runId, stepId, taskId, "worker", 1,
                        executionReceiptId, EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT,
                        EvidenceIntegrity.VERIFIED, VerificationStatus.PASSED, hash, hash, NOW, null, NOW)
        );
        for (Runnable constructor : invalid) {
            assertThatIllegalArgumentException().isThrownBy(constructor::run);
        }

        assertThatNullPointerException().isThrownBy(() -> new EvidenceReceipt(
                id, workspaceId, runId, stepId, taskId, "worker", 1, executionReceiptId,
                null, EvidenceOrigin.EXECUTION_RECEIPT, EvidenceIntegrity.VERIFIED,
                VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW
        ));
        assertThatNullPointerException().isThrownBy(() -> new EvidenceReceipt(
                id, workspaceId, runId, stepId, taskId, "worker", 1, executionReceiptId,
                EvidenceKind.CHECK, null, EvidenceIntegrity.VERIFIED,
                VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW
        ));
        assertThatNullPointerException().isThrownBy(() -> new EvidenceReceipt(
                id, workspaceId, runId, stepId, taskId, "worker", 1, executionReceiptId,
                EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT, null,
                VerificationStatus.PASSED, hash, hash, NOW, NOW, NOW
        ));
        assertThatNullPointerException().isThrownBy(() -> new EvidenceReceipt(
                id, workspaceId, runId, stepId, taskId, "worker", 1, executionReceiptId,
                EvidenceKind.CHECK, EvidenceOrigin.EXECUTION_RECEIPT, EvidenceIntegrity.VERIFIED,
                null, hash, hash, NOW, NOW, NOW
        ));
    }

    private EvidenceReceipt receipt(
            EvidenceOrigin origin,
            EvidenceIntegrity integrity,
            long fencingToken,
            UUID executionReceiptId,
            String sourceDigest,
            Instant verifiedAt
    ) {
        return new EvidenceReceipt(
                UUID.randomUUID(),
                UUID.randomUUID(),
                integrity == EvidenceIntegrity.VERIFIED ? UUID.randomUUID() : null,
                integrity == EvidenceIntegrity.VERIFIED ? UUID.randomUUID() : null,
                integrity == EvidenceIntegrity.VERIFIED ? UUID.randomUUID() : null,
                integrity == EvidenceIntegrity.VERIFIED ? "worker-1" : null,
                fencingToken,
                executionReceiptId,
                EvidenceKind.CHECK,
                origin,
                integrity,
                VerificationStatus.PASSED,
                "A".repeat(64),
                sourceDigest,
                NOW,
                verifiedAt,
                NOW
        );
    }
}
