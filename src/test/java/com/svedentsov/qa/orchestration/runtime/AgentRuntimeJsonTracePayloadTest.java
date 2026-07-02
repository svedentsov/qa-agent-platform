package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeJsonTracePayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void writeRedactedSerializesTraceWithoutSensitiveValues() throws Exception {
        String secret = "TOKEN_SECRET_JSON_TRACE_PAYLOAD_20260630";
        List<Map<String, Object>> trace = List.of(Map.of(
                "event", "agent_runtime_final_answer",
                "details", Map.of(
                        "content", "raw token=" + secret,
                        "authorization", "Bearer " + secret,
                        "tokenCount", 42,
                        "nested", Map.of("password", secret)
                )
        ));

        String json = AgentRuntimeJsonTracePayload.writeRedacted(trace, objectMapper);
        List<Map<String, Object>> redacted = AgentRuntimeJsonTracePayload.redactedCopy(trace);

        assertThat(json)
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(redacted.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(json).contains("\"tokenCount\":42");
    }

    @Test
    void parseOrThrowRejectsNonArrayTraceRoot() {
        assertThatThrownBy(() -> AgentRuntimeJsonTracePayload.parseOrThrow("{\"event\":\"x\"}", objectMapper))
                .hasMessageContaining("JSON-трасса должна быть массивом");
    }

    @Test
    void parseOrThrowReturnsDeepImmutableTraceSnapshot() throws Exception {
        List<Map<String, Object>> trace = AgentRuntimeJsonTracePayload.parseOrThrow("""
                [{
                  "event": "runtime_recoverable_checkpoint",
                  "details": {
                    "marker": "checkpoint-1",
                    "nested": {"status": "ready"},
                    "steps": [{"name": "loaded"}]
                  }
                }]
                """, objectMapper);

        Map<String, Object> event = trace.get(0);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        List<?> steps = (List<?>) details.get("steps");
        Map<?, ?> step = (Map<?, ?>) steps.get(0);

        assertThatThrownBy(() -> trace.add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> event.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(details).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableList(steps).add(Map.of("name", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(step).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private Map<Object, Object> mutableMap(Object value) {
        return (Map) value;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private List<Object> mutableList(Object value) {
        return (List) value;
    }
}
