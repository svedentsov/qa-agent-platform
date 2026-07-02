package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeTraceEventPayloadTest {

    @Test
    void preservesNullableDetailsAndKeepsThemImmutable() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("scheduledHeartbeatAt", null);

        ScheduledAgentRuntimeTraceEventPayload event = new ScheduledAgentRuntimeTraceEventPayload(
                "scheduled_agent_runtime_result",
                "Результат сохранен.",
                details
        );

        Map<?, ?> eventDetails = (Map<?, ?>) event.toMap().get("details");

        assertThat(eventDetails.get("scheduledHeartbeatAt")).isNull();
        assertThatThrownBy(() -> event.toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> event.details().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsMessageAndDetailsBeforeExportingDirectTraceEventPayload() {
        String secret = "TOKEN_SECRET_SCHEDULED_TRACE_EVENT_20260630";

        Map<String, Object> event = new ScheduledAgentRuntimeTraceEventPayload(
                "scheduled_agent_runtime_result",
                "scheduled token=" + secret,
                Map.of(
                        "scheduledCatchupPolicy", "skip token=" + secret,
                        "authorization", "Bearer " + secret,
                        "safeMetricCount", 5
                )
        ).toMap();

        assertThat(event.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event.get("event")).isEqualTo("scheduled_agent_runtime_result");
        assertThat(event.get("message").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event.get("details")).isInstanceOf(Map.class);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("scheduledCatchupPolicy").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("safeMetricCount")).isEqualTo(5);
    }

    @Test
    void snapshotsNestedDetailsBeforeExportingDirectTraceEventPayload() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("diagnostics", nested);
        ScheduledAgentRuntimeTraceEventPayload payload = new ScheduledAgentRuntimeTraceEventPayload(
                "scheduled_agent_runtime_result",
                "Результат сохранен.",
                details
        );

        nested.put("status", "mutated");

        Map<String, Object> event = payload.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDetails = (Map<String, Object>) event.get("details");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDiagnostics = (Map<String, Object>) exportedDetails.get("diagnostics");
        assertThat(exportedDiagnostics).containsEntry("status", "initial");
        assertThatThrownBy(() -> exportedDiagnostics.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
