package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.springframework.stereotype.Component;

/** Исчерпывающее правило: ручное наблюдение не становится подтверждённой находкой. */
@Component
public final class FindingTransitionPolicy {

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
        if (facts.manualOrigin() && (to == VerificationStatus.PASSED || to == VerificationStatus.FAILED)) {
            return TransitionDecision.deny("MANUAL_FINDING_UNVERIFIED");
        }
        return switch (from) {
            case UNKNOWN -> switch (to) {
                case READY -> facts.verifiedEvidence()
                    ? TransitionDecision.allow("FINDING_READY")
                    : TransitionDecision.deny("VERIFIED_EVIDENCE_REQUIRED");
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("FINDING_STOPPED");
                case UNKNOWN, RUNNING, PASSED, FAILED, TIMED_OUT -> TransitionDecision.deny("FINDING_NOT_READY");
            };
            case READY -> switch (to) {
                case RUNNING -> TransitionDecision.allow("FINDING_REVIEW_STARTED");
                case PASSED, FAILED -> verifiedTerminal(facts);
                case BLOCKED, CANCELLED, SKIPPED -> TransitionDecision.allow("FINDING_STOPPED");
                case UNKNOWN, READY, TIMED_OUT -> TransitionDecision.deny("FINDING_INVALID_READY_TRANSITION");
            };
            case RUNNING -> switch (to) {
                case PASSED, FAILED -> verifiedTerminal(facts);
                case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> TransitionDecision.allow("FINDING_REVIEW_TERMINATED");
                case UNKNOWN, READY, RUNNING -> TransitionDecision.deny("FINDING_CANNOT_MOVE_BACKWARD");
            };
            case PASSED, FAILED, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED ->
                TransitionDecision.deny("FINDING_TERMINAL");
        };
    }

    private TransitionDecision verifiedTerminal(VerificationTransitionContext context) {
        return context.verifiedEvidence()
            ? TransitionDecision.allow("VERIFIED_FINDING_RESULT")
            : TransitionDecision.deny("VERIFIED_EVIDENCE_REQUIRED");
    }
}
