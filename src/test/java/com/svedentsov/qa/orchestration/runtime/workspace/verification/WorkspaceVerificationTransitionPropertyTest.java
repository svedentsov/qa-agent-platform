package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceVerificationTransitionPropertyTest {

    @Test
    void arbitraryManualSequencesNeverReachPassed() {
        WorkspaceCheckTransitionPolicy policy = new WorkspaceCheckTransitionPolicy();
        Random random = new Random(403L);

        for (int sample = 0; sample < 10_000; sample++) {
            VerificationStatus current = VerificationStatus.UNKNOWN;
            for (int step = 0; step < 20; step++) {
                VerificationStatus candidate = VerificationStatus.values()[
                    random.nextInt(VerificationStatus.values().length)];
                TransitionDecision decision = policy.evaluate(
                    current, candidate, VerificationTransitionContext.manual());
                if (decision.allowed()) {
                    current = candidate;
                }
                assertThat(current).isNotEqualTo(VerificationStatus.PASSED);
                if (current.terminal()) {
                    break;
                }
            }
        }
    }

    @Test
    void arbitraryUnverifiedRetestSequencesNeverReachPassed() {
        RetestRunTransitionPolicy policy = new RetestRunTransitionPolicy();
        Random random = new Random(413L);

        for (int sample = 0; sample < 10_000; sample++) {
            VerificationStatus current = VerificationStatus.UNKNOWN;
            for (int step = 0; step < 20; step++) {
                VerificationStatus candidate = VerificationStatus.values()[
                    random.nextInt(VerificationStatus.values().length)];
                VerificationTransitionContext incomplete = new VerificationTransitionContext(
                    true, false, true, true, false);
                TransitionDecision decision = policy.evaluate(current, candidate, incomplete);
                if (decision.allowed()) {
                    current = candidate;
                }
                assertThat(current).isNotEqualTo(VerificationStatus.PASSED);
                if (current.terminal()) {
                    break;
                }
            }
        }
    }
}
