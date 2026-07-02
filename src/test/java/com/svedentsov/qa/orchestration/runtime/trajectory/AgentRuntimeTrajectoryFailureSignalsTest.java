package com.svedentsov.qa.orchestration.runtime.trajectory;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryFailureSignalsTest {

    @Test
    void keepsFailureSignalsJsonShapeAndImmutableMapContract() {
        Map<String, Object> signals = new AgentRuntimeTrajectoryFailureSignals(
                true,
                false,
                true,
                false,
                true
        ).toMap();

        assertThat(new ArrayList<>(signals.keySet())).containsExactly(
                "containsError",
                "fallback",
                "pendingApproval",
                "recoverableFailure",
                "hasFinalAnswerEvent"
        );
        assertThat(signals)
                .containsEntry("containsError", true)
                .containsEntry("fallback", false)
                .containsEntry("pendingApproval", true)
                .containsEntry("recoverableFailure", false)
                .containsEntry("hasFinalAnswerEvent", true);
        assertThatThrownBy(() -> signals.put("extra", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
