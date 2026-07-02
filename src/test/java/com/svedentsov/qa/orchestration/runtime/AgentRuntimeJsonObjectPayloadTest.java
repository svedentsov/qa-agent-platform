package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeJsonObjectPayloadTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parseOrEmptyReturnsDeepImmutableObjectSnapshot() throws Exception {
        Map<String, Object> payload = AgentRuntimeJsonObjectPayload.parseOrEmpty("""
                {
                  "status": "ready",
                  "nested": {
                    "count": 1,
                    "nullable": null
                  },
                  "steps": [{"name": "loaded"}]
                }
                """, objectMapper);

        Map<?, ?> nested = (Map<?, ?>) payload.get("nested");
        List<?> steps = (List<?>) payload.get("steps");
        Map<?, ?> step = (Map<?, ?>) steps.get(0);

        assertThat(payload).containsEntry("status", "ready");
        assertThat(nested.containsKey("nullable")).isTrue();
        assertThat(nested.get("nullable")).isNull();
        assertThatThrownBy(() -> payload.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(nested).put("late", true))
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
