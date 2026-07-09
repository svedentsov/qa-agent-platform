package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeLoopTraceItemTest {

    @Test
    void exportsTraceItemInStableOrder() {
        Instant timestamp = Instant.parse("2026-06-30T00:00:00Z");

        assertThat(AgentRuntimeLoopTraceItem
                .from("agent_runtime_observation", "Наблюдение готово", Map.of("status", "SUCCESS"), timestamp)
                .toMap())
                .containsExactly(
                        Map.entry("event", "agent_runtime_observation"),
                        Map.entry("message", "Наблюдение готово"),
                        Map.entry("timestamp", "2026-06-30T00:00:00Z"),
                        Map.entry("details", Map.of("status", "SUCCESS"))
                );
    }

    @Test
    void normalizesMissingValues() {
        assertThat(AgentRuntimeLoopTraceItem.from(null, null, null, null).toMap())
                .containsEntry("event", "")
                .containsEntry("message", "")
                .containsEntry("timestamp", "")
                .containsEntry("details", Map.of());
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedDetailsAndExportsImmutableTraceItemMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("result", nested);

        AgentRuntimeLoopTraceItem traceItem = AgentRuntimeLoopTraceItem.from(
                "agent_runtime_observation",
                "Наблюдение готово",
                details,
                Instant.parse("2026-06-30T00:00:00Z")
        );
        nested.put("status", "mutated");

        Map<String, Object> exported = traceItem.toMap();
        Map<String, Object> exportedDetails = (Map<String, Object>) exported.get("details");
        Map<String, Object> exportedResult = (Map<String, Object>) exportedDetails.get("result");

        assertThat(exportedResult).containsEntry("status", "initial");
        assertThatThrownBy(() -> exported.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedResult.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
