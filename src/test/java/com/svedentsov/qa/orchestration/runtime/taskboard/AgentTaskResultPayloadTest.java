package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskResultPayloadTest {

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void normalizesRawWorkerResultBeforeRedacting() {
        String secret = "TOKEN_SECRET_TASK_RESULT_BOUNDARY_20260701";
        Map nested = new LinkedHashMap();
        nested.put(456, "nested token=" + secret);
        nested.put(null, "ignored nested");
        Map result = new LinkedHashMap();
        result.put(123, "visible");
        result.put(null, "ignored root");
        result.put("token", secret);
        result.put("nested", nested);

        Map<String, Object> redacted = AgentTaskResultPayload
                .fromWorker((Map<String, Object>) result)
                .redactedValues();
        Map<String, Object> redactedNested = (Map<String, Object>) redacted.get("nested");

        assertThat(redacted)
                .containsEntry("123", "visible")
                .containsEntry("token", AgentRuntimeRedactor.REDACTED)
                .doesNotContainKey(null);
        assertThat(redacted.containsKey(123)).isFalse();
        assertThat(redactedNested)
                .containsEntry("456", "nested token=" + AgentRuntimeRedactor.REDACTED)
                .doesNotContainKey(null);
        assertThat(redactedNested.containsKey(456)).isFalse();
        assertThatThrownBy(() -> redacted.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> redactedNested.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
