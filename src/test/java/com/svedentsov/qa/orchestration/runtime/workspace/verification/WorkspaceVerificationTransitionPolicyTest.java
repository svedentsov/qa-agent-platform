package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceVerificationTransitionPolicyTest {
    private final WorkspaceCheckTransitionPolicy checks = new WorkspaceCheckTransitionPolicy();
    private final FindingTransitionPolicy findings = new FindingTransitionPolicy();
    private final RetestRunTransitionPolicy retests = new RetestRunTransitionPolicy();
    private final DefectTransitionPolicy defects = new DefectTransitionPolicy();

    @Test
    void policiesAreExhaustiveForEveryStatusPair() {
        for (VerificationStatus from : VerificationStatus.values()) {
            for (VerificationStatus to : VerificationStatus.values()) {
                assertThat(checks.evaluate(from, to, VerificationTransitionContext.none())).isNotNull();
                assertThat(findings.evaluate(from, to, VerificationTransitionContext.none())).isNotNull();
                assertThat(retests.evaluate(from, to, VerificationTransitionContext.none())).isNotNull();
            }
        }
        for (DefectStatus from : DefectStatus.values()) {
            for (DefectStatus to : DefectStatus.values()) {
                assertThat(defects.evaluate(from, to, VerificationTransitionContext.none())).isNotNull();
            }
        }
    }

    @Test
    void manualRecordsNeverBecomeVerifiedPassed() {
        VerificationTransitionContext manual = VerificationTransitionContext.manual();
        VerificationTransitionContext manualWithEvidence = new VerificationTransitionContext(
            true, false, false, false, true);

        assertThat(checks.evaluate(VerificationStatus.UNKNOWN, VerificationStatus.PASSED, manual).allowed()).isFalse();
        assertThat(checks.evaluate(VerificationStatus.READY, VerificationStatus.PASSED, manual).allowed()).isFalse();
        assertThat(findings.evaluate(VerificationStatus.UNKNOWN, VerificationStatus.PASSED, manual).allowed()).isFalse();
        assertThat(findings.evaluate(VerificationStatus.RUNNING, VerificationStatus.PASSED, manual).allowed()).isFalse();
        assertThat(checks.evaluate(
            VerificationStatus.READY, VerificationStatus.PASSED, manualWithEvidence).allowed()).isFalse();
        assertThat(findings.evaluate(
            VerificationStatus.UNKNOWN, VerificationStatus.READY, manualWithEvidence).allowed()).isFalse();
    }

    @Test
    void checkPassAndFindingConfirmationRequireVerifiedEvidence() {
        assertThat(checks.evaluate(
            VerificationStatus.RUNNING, VerificationStatus.PASSED, VerificationTransitionContext.none()).allowed()).isFalse();
        assertThat(checks.evaluate(
            VerificationStatus.RUNNING, VerificationStatus.PASSED, VerificationTransitionContext.verified()).allowed()).isTrue();
        assertThat(findings.evaluate(
            VerificationStatus.READY, VerificationStatus.PASSED, VerificationTransitionContext.none()).allowed()).isFalse();
        assertThat(findings.evaluate(
            VerificationStatus.READY, VerificationStatus.PASSED, VerificationTransitionContext.verified()).allowed()).isTrue();
    }

    @Test
    void successfulRetestAndDefectCloseRequireNewerSeparateVerifiedRun() {
        VerificationTransitionContext incomplete = VerificationTransitionContext.verified();
        VerificationTransitionContext complete = VerificationTransitionContext.verifiedRetest();

        assertThat(retests.evaluate(VerificationStatus.RUNNING, VerificationStatus.PASSED, incomplete).allowed()).isFalse();
        assertThat(retests.evaluate(VerificationStatus.RUNNING, VerificationStatus.PASSED, complete).allowed()).isTrue();
        assertThat(defects.evaluate(DefectStatus.RETEST_PASSED, DefectStatus.CLOSED, incomplete).allowed()).isFalse();
        assertThat(defects.evaluate(DefectStatus.RETEST_PASSED, DefectStatus.CLOSED, complete).allowed()).isTrue();
    }

    @Test
    void everyTerminalCheckStateRejectsChangingItsMeaning() {
        EnumSet<VerificationStatus> terminal = EnumSet.of(
            VerificationStatus.PASSED,
            VerificationStatus.FAILED,
            VerificationStatus.BLOCKED,
            VerificationStatus.TIMED_OUT,
            VerificationStatus.CANCELLED,
            VerificationStatus.SKIPPED
        );
        for (VerificationStatus from : terminal) {
            for (VerificationStatus to : VerificationStatus.values()) {
                if (to != from) {
                    assertThat(checks.evaluate(from, to, VerificationTransitionContext.verifiedRetest()).allowed()).isFalse();
                }
            }
        }
    }
}
