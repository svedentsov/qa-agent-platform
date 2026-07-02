package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRecoverableExceptionTest {

    @Test
    void constructorTakesDeepImmutableTraceSnapshot() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("checkpointId", "checkpoint-1");
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", AgentRuntimeTraceEvent.RUNTIME_RECOVERABLE_CHECKPOINT);
        event.put("details", details);
        List<Map<String, Object>> trace = new ArrayList<>();
        trace.add(event);

        AgentRuntimeRecoverableException exception = new AgentRuntimeRecoverableException("recoverable", trace);

        details.put("checkpointId", "mutated");
        event.put("late", true);
        trace.add(Map.of("event", "late"));

        Map<String, Object> copiedEvent = exception.trace().get(0);
        Map<?, ?> copiedDetails = (Map<?, ?>) copiedEvent.get("details");
        assertThat(exception.trace()).hasSize(1);
        assertThat(copiedDetails.get("checkpointId")).isEqualTo("checkpoint-1");
        assertThatThrownBy(() -> exception.trace().add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedEvent.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(copiedDetails).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private Map<Object, Object> mutableMap(Object value) {
        return (Map) value;
    }
}
