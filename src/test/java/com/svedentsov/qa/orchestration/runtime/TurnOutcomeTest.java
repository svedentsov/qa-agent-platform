package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class TurnOutcomeTest {

    @Test
    void mapsEveryRuntimeStatusExhaustivelyWithoutUsingContent() {
        assertThat(Arrays.stream(AgentRuntimeStatus.values())
                .map(TurnOutcome::fromRuntimeStatus))
                .containsExactly(
                        TurnOutcome.SUCCEEDED,
                        TurnOutcome.PENDING_APPROVAL,
                        TurnOutcome.CONTROLLED_STOP,
                        TurnOutcome.PROVIDER_ERROR,
                        TurnOutcome.BUDGET_EXHAUSTED,
                        TurnOutcome.TIMED_OUT,
                        TurnOutcome.CANCELLED,
                        TurnOutcome.PARTIAL,
                        TurnOutcome.FAILED
                );
    }

    @Test
    void keepsSkipBlockPartialTimeoutCancelAndApprovalDistinct() {
        assertThat(TurnOutcome.fromLegacy("SKIPPED")).isEqualTo(TurnOutcome.SKIPPED);
        assertThat(TurnOutcome.fromLegacy("BLOCKED")).isEqualTo(TurnOutcome.BLOCKED);
        assertThat(TurnOutcome.fromLegacy("INCOMPLETE")).isEqualTo(TurnOutcome.PARTIAL);
        assertThat(TurnOutcome.fromLegacy("TIMEOUT")).isEqualTo(TurnOutcome.TIMED_OUT);
        assertThat(TurnOutcome.fromLegacy("CANCELLED")).isEqualTo(TurnOutcome.CANCELLED);
        assertThat(TurnOutcome.fromLegacy("PENDING_APPROVAL")).isEqualTo(TurnOutcome.PENDING_APPROVAL);
    }

    @Test
    void unknownOrMissingLegacyStatusFailsClosedAsPartial() {
        assertThat(TurnOutcome.fromLegacy(null)).isEqualTo(TurnOutcome.PARTIAL);
        assertThat(TurnOutcome.fromLegacy("new-future-status")).isEqualTo(TurnOutcome.PARTIAL);
        assertThat(TurnOutcome.fromLegacy("new-future-status").successful()).isFalse();
    }

    @Test
    void missingCombinedOutcomeCannotBecomeSuccess() {
        assertThat(TurnOutcome.combine(null, null)).isEqualTo(TurnOutcome.PARTIAL);
        assertThat(TurnOutcome.combine(TurnOutcome.SUCCEEDED, null)).isEqualTo(TurnOutcome.PARTIAL);
        assertThat(TurnOutcome.combine(null, TurnOutcome.SUCCEEDED)).isEqualTo(TurnOutcome.PARTIAL);
    }
}
