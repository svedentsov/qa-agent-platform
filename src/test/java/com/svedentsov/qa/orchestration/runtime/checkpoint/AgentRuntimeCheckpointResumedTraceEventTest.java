package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCheckpointResumedTraceEventTest {

    @Test
    void redactsCheckpointMarkerAndActorBeforeExportingResumeTrace() {
        String secret = "TOKEN_SECRET_CHECKPOINT_RESUME_20260630";
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Map<String, Object> event = new AgentRuntimeCheckpointResumedTraceEvent(
                taskId,
                sessionId,
                "checkpoint token=" + secret,
                "marker token=" + secret,
                "actor token=" + secret,
                Instant.parse("2026-06-30T00:00:00Z")
        ).toMap();

        assertThat(event.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event)
                .containsEntry("event", AgentRuntimeTraceEvent.RUNTIME_CHECKPOINT_RESUMED)
                .containsEntry("timestamp", "2026-06-30T00:00:00Z");
        assertThat(event.get("details")).isInstanceOf(Map.class);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("taskId")).isEqualTo(taskId.toString());
        assertThat(details.get("sessionId")).isEqualTo(sessionId.toString());
        assertThat(details.get("resumed")).isEqualTo(true);
        assertThat(details.get("payloadRedacted")).isEqualTo(true);
        assertThat(details.get("checkpointId").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("marker").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("actor").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThatThrownBy(() -> event.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableDetails(details).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void detailsUseStableFallbacksWithoutRawPayload() {
        Map<String, Object> details = new AgentRuntimeCheckpointResumedTraceDetails(
                null,
                null,
                null,
                " ",
                null
        ).toMap();

        assertThat(details)
                .containsEntry("taskId", "")
                .containsEntry("sessionId", "")
                .containsEntry("checkpointId", "")
                .containsEntry("marker", "")
                .containsEntry("actor", "agent-runtime-user")
                .containsEntry("resumed", true)
                .containsEntry("payloadRedacted", true);
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<Object, Object> mutableDetails(Map<?, ?> details) {
        return (Map) details;
    }
}
