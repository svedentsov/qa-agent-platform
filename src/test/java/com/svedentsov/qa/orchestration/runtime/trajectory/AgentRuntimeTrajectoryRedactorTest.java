package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryRedactorTest {

    private final AgentRuntimeTrajectoryRedactor redactor = new AgentRuntimeTrajectoryRedactor();

    @Test
    @SuppressWarnings("unchecked")
    void redactTraceReturnsImmutableSnapshotWithoutLeakingLateMutations() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("token", "TOKEN_SECRET_TRAJECTORY_REDACTOR_20260701");
        details.put("message", "безопасное событие");
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "agent_runtime_decision");
        event.put("details", details);
        List<Map<String, Object>> trace = new ArrayList<>();
        trace.add(event);

        List<Map<String, Object>> redacted = redactor.redactTrace(trace);
        details.put("lateMutation", "не должно попасть в результат");
        trace.add(Map.of("event", "late_event"));

        assertThat(redacted).hasSize(1);
        Map<String, Object> redactedEvent = redacted.get(0);
        Map<String, Object> redactedDetails = (Map<String, Object>) redactedEvent.get("details");
        assertThat(redactedEvent).containsEntry("event", "agent_runtime_decision");
        assertThat(redactedDetails)
                .containsEntry("token", AgentRuntimeRedactor.REDACTED)
                .containsEntry("message", "безопасное событие")
                .doesNotContainKey("lateMutation");
        assertThatThrownBy(() -> redacted.add(Map.<String, Object>of("event", "mutated")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> redactedEvent.put("event", "mutated"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> redactedDetails.put("token", "mutated"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
