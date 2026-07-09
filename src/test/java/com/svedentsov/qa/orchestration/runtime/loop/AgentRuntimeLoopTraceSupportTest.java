package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeLoopTraceSupportTest {

    private final AgentRuntimeLoopTraceSupport traceSupport = new AgentRuntimeLoopTraceSupport(new AgentWorkflowProperties());

    @Test
    @SuppressWarnings("unchecked")
    void withBudgetDetailsReturnsDeepImmutableDetailsSnapshot() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        nested.put("steps", new ArrayList<>(List.of("started")));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("result", nested);

        Map<String, Object> enriched = traceSupport.withBudgetDetails(details, null, 0);
        nested.put("status", "mutated");
        ((List<String>) nested.get("steps")).add("mutated");

        Map<String, Object> result = (Map<String, Object>) enriched.get("result");
        assertThat(result.get("status")).isEqualTo("initial");
        assertThat((List<String>) result.get("steps")).containsExactly("started");
        assertThatThrownBy(() -> enriched.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<String>) result.get("steps")).add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void traceSnapshotReturnsDeepImmutableTraceSnapshot() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "initial");
        details.put("steps", new ArrayList<>(List.of("started")));
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "agent_runtime_observation");
        event.put("details", details);
        List<Map<String, Object>> trace = new ArrayList<>(List.of(event));

        List<Map<String, Object>> snapshot = traceSupport.traceSnapshot(trace);
        event.put("event", "mutated");
        details.put("status", "mutated");
        ((List<String>) details.get("steps")).add("mutated");

        assertThat(snapshot).hasSize(1);
        assertThat(snapshot.getFirst()).containsEntry("event", "agent_runtime_observation");
        Map<String, Object> copiedDetails = (Map<String, Object>) snapshot.getFirst().get("details");
        assertThat(copiedDetails.get("status")).isEqualTo("initial");
        assertThat((List<String>) copiedDetails.get("steps")).containsExactly("started");
        assertThatThrownBy(() -> snapshot.add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> snapshot.getFirst().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<String>) copiedDetails.get("steps")).add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
