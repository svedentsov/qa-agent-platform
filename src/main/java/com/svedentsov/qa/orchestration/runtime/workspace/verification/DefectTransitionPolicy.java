package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.springframework.stereotype.Component;

/** Исчерпывающее правило переходов дефекта и его ретеста. */
@Component
public final class DefectTransitionPolicy {

    public TransitionDecision evaluate(
        DefectStatus from,
        DefectStatus to,
        VerificationTransitionContext context
    ) {
        java.util.Objects.requireNonNull(from, "from");
        java.util.Objects.requireNonNull(to, "to");
        VerificationTransitionContext facts = context == null ? VerificationTransitionContext.none() : context;
        if (from == to) {
            return TransitionDecision.allow("IDEMPOTENT_REPLAY");
        }
        return switch (from) {
            case UNKNOWN -> switch (to) {
                case READY -> verified(facts, "DEFECT_READY");
                case OPEN -> verified(facts, "VERIFIED_DEFECT_OPENED");
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("DEFECT_STOPPED");
                case UNKNOWN, RUNNING, FIXED, RETEST_READY, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, TIMED_OUT, CLOSED -> TransitionDecision.deny("DEFECT_NOT_READY");
            };
            case READY -> switch (to) {
                case RUNNING -> TransitionDecision.allow("DEFECT_TRIAGE_STARTED");
                case OPEN -> verified(facts, "VERIFIED_DEFECT_OPENED");
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("DEFECT_STOPPED");
                case UNKNOWN, READY, FIXED, RETEST_READY, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, TIMED_OUT, CLOSED -> TransitionDecision.deny("DEFECT_INVALID_READY_TRANSITION");
            };
            case RUNNING -> switch (to) {
                case OPEN -> verified(facts, "VERIFIED_DEFECT_OPENED");
                case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> TransitionDecision.allow("DEFECT_TRIAGE_TERMINATED");
                case UNKNOWN, READY, RUNNING, FIXED, RETEST_READY, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, CLOSED -> TransitionDecision.deny("DEFECT_TRIAGE_INCOMPLETE");
            };
            case OPEN -> switch (to) {
                case FIXED -> facts.fixLinked()
                    ? TransitionDecision.allow("FIX_LINKED")
                    : TransitionDecision.deny("FIX_REFERENCE_REQUIRED");
                case BLOCKED, CANCELLED -> TransitionDecision.allow("DEFECT_STOPPED");
                case UNKNOWN, READY, RUNNING, OPEN, RETEST_READY, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, TIMED_OUT, SKIPPED, CLOSED -> TransitionDecision.deny("DEFECT_FIX_REQUIRED");
            };
            case FIXED -> switch (to) {
                case RETEST_READY -> facts.fixLinked() && facts.separateRun()
                    ? TransitionDecision.allow("SEPARATE_RETEST_LINKED")
                    : TransitionDecision.deny("SEPARATE_RETEST_REQUIRED");
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("RETEST_STOPPED");
                case UNKNOWN, READY, RUNNING, OPEN, FIXED, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, TIMED_OUT, CLOSED -> TransitionDecision.deny("RETEST_NOT_READY");
            };
            case RETEST_READY -> switch (to) {
                case RETEST_RUNNING -> TransitionDecision.allow("RETEST_STARTED");
                case RETEST_PASSED, RETEST_FAILED -> verifiedRetest(facts);
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("RETEST_STOPPED");
                case UNKNOWN, READY, RUNNING, OPEN, FIXED, RETEST_READY, RETEST_UNKNOWN, TIMED_OUT, CLOSED ->
                    TransitionDecision.deny("RETEST_INVALID_READY_TRANSITION");
            };
            case RETEST_RUNNING -> switch (to) {
                case RETEST_PASSED, RETEST_FAILED -> verifiedRetest(facts);
                case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> TransitionDecision.allow("RETEST_TERMINATED");
                case UNKNOWN, READY, RUNNING, OPEN, FIXED, RETEST_READY, RETEST_RUNNING,
                     RETEST_UNKNOWN, CLOSED -> TransitionDecision.deny("RETEST_CANNOT_MOVE_BACKWARD");
            };
            case RETEST_FAILED -> switch (to) {
                case FIXED -> facts.fixLinked()
                    ? TransitionDecision.allow("NEW_FIX_LINKED")
                    : TransitionDecision.deny("FIX_REFERENCE_REQUIRED");
                case BLOCKED, CANCELLED -> TransitionDecision.allow("DEFECT_STOPPED");
                case UNKNOWN, READY, RUNNING, OPEN, RETEST_READY, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, TIMED_OUT, SKIPPED, CLOSED -> TransitionDecision.deny("NEW_FIX_REQUIRED");
            };
            case RETEST_PASSED -> switch (to) {
                case CLOSED -> verifiedRetest(facts);
                case UNKNOWN, READY, RUNNING, OPEN, FIXED, RETEST_READY, RETEST_RUNNING, RETEST_PASSED,
                     RETEST_FAILED, RETEST_UNKNOWN, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED ->
                    TransitionDecision.deny("VERIFIED_RETEST_REQUIRED_TO_CLOSE");
            };
            case RETEST_UNKNOWN -> switch (to) {
                case FIXED -> facts.fixLinked()
                    ? TransitionDecision.allow("LEGACY_RETEST_REOPENED")
                    : TransitionDecision.deny("FIX_REFERENCE_REQUIRED");
                case RETEST_READY -> facts.separateRun() && facts.fixLinked()
                    ? TransitionDecision.allow("NEW_RETEST_LINKED")
                    : TransitionDecision.deny("SEPARATE_RETEST_REQUIRED");
                case UNKNOWN, READY, RUNNING, OPEN, RETEST_RUNNING, RETEST_PASSED, RETEST_FAILED,
                     RETEST_UNKNOWN, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED, CLOSED ->
                    TransitionDecision.deny("LEGACY_RETEST_NOT_VERIFIED");
            };
            case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED, CLOSED -> TransitionDecision.deny("DEFECT_TERMINAL");
        };
    }

    private TransitionDecision verified(VerificationTransitionContext context, String reason) {
        return context.verifiedEvidence() && !context.manualOrigin()
            ? TransitionDecision.allow(reason)
            : TransitionDecision.deny("VERIFIED_EVIDENCE_REQUIRED");
    }

    private TransitionDecision verifiedRetest(VerificationTransitionContext context) {
        return context.verifiedEvidence() && context.newerReceipt() && context.separateRun() && context.fixLinked()
            ? TransitionDecision.allow("VERIFIED_NEWER_RETEST_RECEIPT")
            : TransitionDecision.deny("VERIFIED_NEWER_RETEST_RECEIPT_REQUIRED");
    }
}
