package com.svedentsov.qa.orchestration.runtime.schedule;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeTraceDataReaderTest {

    @Test
    void readsTraceEventsAndNormalizesKeys() {
        Map<Object, Object> rawEvent = new LinkedHashMap<>();
        rawEvent.put("event", "scheduled_agent_runtime_incomplete");
        rawEvent.put(42, "answer");
        rawEvent.put(null, "hidden");

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTraceDataReader.traceFromData(
                Map.of("trace", List.of("noise", rawEvent))
        );

        assertThat(trace).hasSize(1);
        assertThat(trace.getFirst())
                .containsExactly(
                        Map.entry("event", "scheduled_agent_runtime_incomplete"),
                        Map.entry("42", "answer")
                );
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsDeepImmutableTraceSnapshot() {
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put("status", "SUCCESS");
        details.put("steps", new java.util.ArrayList<>(List.of("started")));
        Map<Object, Object> rawEvent = new LinkedHashMap<>();
        rawEvent.put("event", "scheduled_agent_runtime_result");
        rawEvent.put("details", details);

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTraceDataReader.traceFromData(
                Map.of("trace", List.of(rawEvent))
        );

        details.put("status", "FAILED");
        ((List<String>) details.get("steps")).add("mutated");

        assertThat(trace.getFirst()).containsEntry("event", "scheduled_agent_runtime_result");
        Map<String, Object> copiedDetails = (Map<String, Object>) trace.getFirst().get("details");
        assertThat(copiedDetails.get("status")).isEqualTo("SUCCESS");
        assertThat((List<String>) copiedDetails.get("steps")).containsExactly("started");
        assertThatThrownBy(() -> trace.add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> trace.getFirst().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<String>) copiedDetails.get("steps")).add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void returnsEmptyTraceWhenDataDoesNotContainTraceList() {
        assertThat(ScheduledAgentRuntimeTraceDataReader.traceFromData(null)).isEmpty();
        assertThat(ScheduledAgentRuntimeTraceDataReader.traceFromData(Map.of())).isEmpty();
        assertThat(ScheduledAgentRuntimeTraceDataReader.traceFromData(Map.of("trace", "not-a-list"))).isEmpty();
    }
}
