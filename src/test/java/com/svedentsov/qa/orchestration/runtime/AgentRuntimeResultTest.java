package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeResultTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsTraceDeeplyAndReturnsImmutableTrace() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "before");
        details.put("steps", new ArrayList<>(List.of("planned")));
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "agent_runtime_observation");
        event.put("details", details);
        List<Map<String, Object>> trace = new ArrayList<>(List.of(event));

        AgentRuntimeResult result = new AgentRuntimeResult(" done ", false, null, trace);

        details.put("status", "after");
        ((List<String>) details.get("steps")).add("mutated");
        event.put("event", "mutation");
        trace.add(Map.of("event", "late"));

        Map<String, Object> copiedEvent = result.trace().getFirst();
        Map<String, Object> copiedDetails = (Map<String, Object>) copiedEvent.get("details");
        List<String> copiedSteps = (List<String>) copiedDetails.get("steps");

        assertThat(result.finalAnswer()).isEqualTo("done");
        assertThat(result.observations()).isEmpty();
        assertThat(result.trace()).hasSize(1);
        assertThat(copiedEvent).containsEntry("event", "agent_runtime_observation");
        assertThat(copiedDetails).containsEntry("status", "before");
        assertThat(copiedSteps).containsExactly("planned");

        assertThatThrownBy(() -> result.trace().add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedEvent.put("event", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedDetails.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
