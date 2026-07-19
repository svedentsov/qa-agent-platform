package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.springframework.stereotype.Component;

/** Исчерпывающее правило переходов отдельного повторного прогона. */
@Component
public final class RetestRunTransitionPolicy {

    public TransitionDecision evaluate(
        VerificationStatus from,
        VerificationStatus to,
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
                case READY -> facts.separateRun() && facts.fixLinked()
                    ? TransitionDecision.allow("RETEST_READY")
                    : TransitionDecision.deny("SEPARATE_RUN_AND_FIX_REQUIRED");
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("RETEST_STOPPED");
                case UNKNOWN, RUNNING, PASSED, FAILED, TIMED_OUT -> TransitionDecision.deny("RETEST_NOT_READY");
            };
            case READY -> switch (to) {
                case RUNNING -> TransitionDecision.allow("RETEST_STARTED");
                case PASSED, FAILED -> verifiedRetest(facts);
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("RETEST_STOPPED");
                case UNKNOWN, READY, TIMED_OUT -> TransitionDecision.deny("RETEST_INVALID_READY_TRANSITION");
            };
            case RUNNING -> switch (to) {
                case PASSED, FAILED -> verifiedRetest(facts);
                case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> TransitionDecision.allow("RETEST_TERMINATED");
                case UNKNOWN, READY, RUNNING -> TransitionDecision.deny("RETEST_CANNOT_MOVE_BACKWARD");
            };
            case PASSED, FAILED, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED ->
                TransitionDecision.deny("RETEST_TERMINAL");
        };
    }

    private TransitionDecision verifiedRetest(VerificationTransitionContext context) {
        return context.verifiedEvidence() && context.newerReceipt() && context.separateRun() && context.fixLinked()
            ? TransitionDecision.allow("VERIFIED_NEWER_RETEST_RECEIPT")
            : TransitionDecision.deny("VERIFIED_NEWER_RETEST_RECEIPT_REQUIRED");
    }
}
