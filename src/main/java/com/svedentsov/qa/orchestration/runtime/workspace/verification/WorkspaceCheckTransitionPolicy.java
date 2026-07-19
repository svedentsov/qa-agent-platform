package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.springframework.stereotype.Component;

/** Исчерпывающее правило переходов проверки. */
@Component
public final class WorkspaceCheckTransitionPolicy {

    public TransitionDecision evaluate(
        VerificationStatus from,
        VerificationStatus to,
        VerificationTransitionContext context
    ) {
        java.util.Objects.requireNonNull(from, "from");
        java.util.Objects.requireNonNull(to, "to");
        VerificationTransitionContext facts = context == null ? VerificationTransitionContext.none() : context;
        if (facts.manualOrigin() && facts.verifiedEvidence()) {
            return TransitionDecision.deny("MANUAL_RECORD_PROVENANCE_IMMUTABLE");
        }
        if (from == to) {
            return TransitionDecision.allow("IDEMPOTENT_REPLAY");
        }
        if (facts.manualOrigin() && to == VerificationStatus.PASSED) {
            return TransitionDecision.deny("MANUAL_PASSED_FORBIDDEN");
        }
        return switch (from) {
            case UNKNOWN -> switch (to) {
                case READY -> TransitionDecision.allow("CHECK_READY");
                case PASSED, FAILED -> verifiedTerminal(facts);
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("CHECK_STOPPED_BEFORE_RUN");
                case UNKNOWN, RUNNING, TIMED_OUT -> TransitionDecision.deny("CHECK_NOT_READY");
            };
            case READY -> switch (to) {
                case RUNNING -> TransitionDecision.allow("CHECK_STARTED");
                case PASSED, FAILED -> verifiedTerminal(facts);
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("CHECK_STOPPED");
                case UNKNOWN, READY, TIMED_OUT -> TransitionDecision.deny("CHECK_INVALID_READY_TRANSITION");
            };
            case RUNNING -> switch (to) {
                case PASSED, FAILED -> verifiedTerminal(facts);
                case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> TransitionDecision.allow("CHECK_TERMINATED");
                case UNKNOWN, READY, RUNNING -> TransitionDecision.deny("CHECK_CANNOT_MOVE_BACKWARD");
            };
            case PASSED, FAILED, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED ->
                TransitionDecision.deny("CHECK_TERMINAL");
        };
    }

    private TransitionDecision verifiedTerminal(VerificationTransitionContext context) {
        return context.verifiedEvidence()
            ? TransitionDecision.allow("VERIFIED_CHECK_RESULT")
            : TransitionDecision.deny("VERIFIED_EVIDENCE_REQUIRED");
    }
}
