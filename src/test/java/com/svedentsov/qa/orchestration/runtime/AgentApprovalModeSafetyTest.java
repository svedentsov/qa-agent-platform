package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentApprovalModeSafetyTest {

    private final AgentApprovalModeSafety safety = new AgentApprovalModeSafety();

    @Test
    void fallsBackUnknownModeToManualApproval() {
        AgentApprovalModeSafety.ApprovalModeDecision decision = safety.normalize("auto-approve-everything");

        assertThat(decision.effectiveMode()).isEqualTo("manual");
        assertThat(decision.requiresManualApproval()).isTrue();
        assertThat(decision.warning()).isTrue();
        assertThat(decision.reason()).isEqualTo("unknown-mode");
        assertThat(safety.trace("auto-approve-everything"))
                .containsEntry("requestedMode", "auto-approve-everything")
                .containsEntry("effectiveMode", "manual")
                .containsEntry("requiresManualApproval", true)
                .containsEntry("warning", true)
                .containsEntry("reason", "unknown-mode");
    }

    @Test
    void keepsKnownModesExplicit() {
        assertThat(safety.normalize("strict").requiresManualApproval()).isTrue();
        assertThat(safety.normalize("disabled").requiresManualApproval()).isFalse();
        assertThat(safety.normalize("manual").warning()).isFalse();
    }

    @Test
    void redactsRequestedModeBeforeExportingTrace() {
        String secret = "TOKEN_SECRET_APPROVAL_MODE_TRACE_20260630";

        assertThat(safety.trace("disabled token=" + secret).toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void traceReturnsImmutableDetails() {
        assertThatThrownBy(() -> safety.trace("manual").put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
