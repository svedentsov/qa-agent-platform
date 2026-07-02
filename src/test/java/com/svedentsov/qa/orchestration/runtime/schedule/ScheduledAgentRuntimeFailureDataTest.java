package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeFailureDataTest {

    @Test
    void exportsFailureErrorMessage() {
        Map<String, Object> data = ScheduledAgentRuntimeFailureData.fromMessage("Runtime failed").toMap();

        assertThat(data).containsEntry(ScheduledAgentRuntimeFailureData.ERROR_KEY, "Runtime failed");
        assertThatThrownBy(() -> data.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void skipsErrorKeyWhenMessageIsNull() {
        Map<String, Object> data = ScheduledAgentRuntimeFailureData.fromMessage(null).toMap();

        assertThat(data)
                .doesNotContainKey(ScheduledAgentRuntimeFailureData.ERROR_KEY)
                .isEmpty();
        assertThatThrownBy(() -> data.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsErrorMessageBeforeExportingMap() {
        String secret = "TOKEN_SECRET_SCHEDULED_FAILURE_DATA_20260701";

        assertThat(ScheduledAgentRuntimeFailureData.fromMessage("failed token=" + secret).toMap())
                .containsEntry(ScheduledAgentRuntimeFailureData.ERROR_KEY, "failed token=" + AgentRuntimeRedactor.REDACTED)
                .doesNotContainValue("failed token=" + secret);
    }
}
