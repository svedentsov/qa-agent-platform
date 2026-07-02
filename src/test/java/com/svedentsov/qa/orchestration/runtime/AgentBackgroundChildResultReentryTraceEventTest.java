package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentBackgroundChildResultReentryTraceEventTest {

    @Test
    void exportsBackgroundChildReentryEventInStableOrderWithoutTimestamp() {
        assertThat(new AgentBackgroundChildResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED,
                "Результат фоновой дочерней задачи добавлен в историю чата.",
                Map.of("target", "read-only-checklist")
        ).toMap())
                .containsExactly(
                        Map.entry("event", AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED),
                        Map.entry("message", "Результат фоновой дочерней задачи добавлен в историю чата."),
                        Map.entry("details", Map.of("target", "read-only-checklist"))
                )
                .doesNotContainKey("timestamp");
    }

    @Test
    void normalizesMissingValues() {
        assertThat(new AgentBackgroundChildResultReentryTraceEvent(null, null, null).toMap())
                .containsExactly(
                        Map.entry("event", ""),
                        Map.entry("message", ""),
                        Map.entry("details", Map.of())
                );
    }

    @Test
    void redactsMessageAndDetailsBeforeExportingDirectReentryEvent() {
        String secret = "TOKEN_SECRET_BACKGROUND_REENTRY_EVENT_20260630";

        Map<String, Object> event = new AgentBackgroundChildResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED,
                "background token=" + secret,
                Map.of(
                        "target", "read-only-checklist token=" + secret,
                        "authorization", "Bearer " + secret,
                        "safeMetricCount", 2
                )
        ).toMap();

        assertThat(event.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event.get("event")).isEqualTo(AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED);
        assertThat(event.get("message").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event.get("details")).isInstanceOf(Map.class);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("target").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("safeMetricCount")).isEqualTo(2);
    }

    @Test
    void snapshotsNestedDetailsAndExportsImmutableEventMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("result", nested);

        AgentBackgroundChildResultReentryTraceEvent traceEvent = new AgentBackgroundChildResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED,
                "Готово",
                details
        );
        nested.put("status", "mutated");

        Map<String, Object> event = traceEvent.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDetails = (Map<String, Object>) event.get("details");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedResult = (Map<String, Object>) exportedDetails.get("result");
        assertThat(exportedResult).containsEntry("status", "initial");
        assertThatThrownBy(() -> event.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedResult.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
