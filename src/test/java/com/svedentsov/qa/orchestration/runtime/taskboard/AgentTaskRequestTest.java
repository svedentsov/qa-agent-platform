package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskRequestTest {

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void normalizesInputAndDefaultsCapabilityProfileAtRequestBoundary() {
        Map nested = new LinkedHashMap();
        nested.put(456, "вложенное значение");
        Map input = new LinkedHashMap();
        input.put(123, "значение");
        input.put(null, "лишнее значение");
        input.put("nested", nested);

        AgentTaskRequest request = new AgentTaskRequest(
                UUID.randomUUID(),
                null,
                "root-cause-analyzer",
                null,
                (Map<String, Object>) input,
                "trace-1"
        );
        nested.put(456, "измененное значение");

        assertThat(request.capabilityProfile()).isEqualTo(CapabilityProfile.AGENT);
        assertThat(request.input())
                .containsEntry("123", "значение")
                .doesNotContainKey(null);
        Map<String, Object> nestedInput = (Map<String, Object>) request.input().get("nested");
        assertThat(nestedInput).containsEntry("456", "вложенное значение");
        assertThatThrownBy(() -> request.input().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> nestedInput.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
