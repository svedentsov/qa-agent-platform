package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MergeReadinessDecisionTest {
    private static final String HASH = "a".repeat(64);

    @Test
    void readyDecisionIsOnlyForManualMergeAndNeverEnablesAutomaticMerge() {
        MergeReadinessDecision decision = decision(MergeReadinessStatus.READY, true, false, List.of());

        assertThat(decision.readyForManualMerge()).isTrue();
        assertThat(decision.automaticMergeEnabled()).isFalse();
        assertThat(decision.automaticMergePolicy()).isEqualTo("DISABLED_UNTIL_GA");
    }

    @Test
    void automaticMergeAndContradictoryReadyFlagAreRejected() {
        assertThatThrownBy(() -> decision(MergeReadinessStatus.READY, true, true, List.of()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> decision(
            MergeReadinessStatus.UNKNOWN, true, false, List.of(MergeReadinessReasonCode.SCM_FACT_UNKNOWN)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownDecisionRequiresAnExplicitReason() {
        assertThatThrownBy(() -> decision(MergeReadinessStatus.UNKNOWN, false, false, List.of()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(decision(
            MergeReadinessStatus.UNKNOWN,
            false,
            false,
            List.of(MergeReadinessReasonCode.RECEIPT_MISSING)
        ).status()).isEqualTo(MergeReadinessStatus.UNKNOWN);
    }

    private MergeReadinessDecision decision(
        MergeReadinessStatus status,
        boolean manualReady,
        boolean automaticMerge,
        List<MergeReadinessReasonCode> reasons
    ) {
        Instant now = Instant.parse("2026-07-11T00:00:00Z");
        return new MergeReadinessDecision(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, status, manualReady,
            automaticMerge, "DISABLED_UNTIL_GA", reasons, HASH, "b".repeat(64),
            new MergeReadinessExecutionVersion(
                1, "workspace.j2.impact-regression", 1, HASH, HASH, HASH,
                "AGENT_DEFAULT", "profile-v1", HASH
            ),
            Optional.empty(), "{}", "decision-key", "qa-user", now, now
        );
    }
}
