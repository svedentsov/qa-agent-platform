package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Факты, на основании которых правило разрешает или запрещает переход. */
public record VerificationTransitionContext(
    boolean verifiedEvidence,
    boolean newerReceipt,
    boolean separateRun,
    boolean fixLinked,
    boolean manualOrigin
) {
    public static VerificationTransitionContext none() {
        return new VerificationTransitionContext(false, false, false, false, false);
    }

    public static VerificationTransitionContext manual() {
        return new VerificationTransitionContext(false, false, false, false, true);
    }

    public static VerificationTransitionContext verified() {
        return new VerificationTransitionContext(true, false, false, false, false);
    }

    public static VerificationTransitionContext verifiedRetest() {
        return new VerificationTransitionContext(true, true, true, true, false);
    }
}
