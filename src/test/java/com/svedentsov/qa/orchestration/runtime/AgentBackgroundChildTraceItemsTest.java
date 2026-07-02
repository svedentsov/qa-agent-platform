package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentBackgroundChildTraceItemsTest {

    @Test
    void readsOnlyMapItemsWithNonBlankEventName() {
        Map<String, Object> valid = new LinkedHashMap<>();
        valid.put("event", "agent_child_runtime_result");
        valid.put("message", "Готово");
        Map<String, Object> withoutEvent = new LinkedHashMap<>();
        withoutEvent.put("message", "Нет имени события");
        Map<String, Object> blankEvent = new LinkedHashMap<>();
        blankEvent.put("event", " ");

        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("childTrace", List.of("noise", withoutEvent, blankEvent, valid))
        );

        assertThat(AgentBackgroundChildTraceItems.fromObservation(observation))
                .containsExactly(valid);
    }

    @Test
    void convertsNonStringKeysAndDropsNullKeys() {
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put("event", 101);
        raw.put(42, "answer");
        raw.put(null, "hidden");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("childTrace", List.of(raw))
        );

        assertThat(AgentBackgroundChildTraceItems.fromObservation(observation).getFirst())
                .containsExactly(
                        Map.entry("event", 101),
                        Map.entry("42", "answer")
                );
    }

    @Test
    void returnsEmptyListWhenChildTraceIsMissing() {
        assertThat(AgentBackgroundChildTraceItems.fromObservation(null)).isEmpty();
        assertThat(AgentBackgroundChildTraceItems.fromObservation(new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of()
        ))).isEmpty();
    }
}
