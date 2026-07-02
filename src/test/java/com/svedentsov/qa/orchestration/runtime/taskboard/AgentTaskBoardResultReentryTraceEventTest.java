package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardResultReentryTraceEventTest {

    @Test
    void exportsTaskBoardReentryEventInStableOrderWithoutTimestamp() {
        assertThat(new AgentTaskBoardResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED,
                "Результат доски задач добавлен в историю чата.",
                Map.of("taskId", "task-1")
        ).toMap())
                .containsExactly(
                        Map.entry("event", AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED),
                        Map.entry("message", "Результат доски задач добавлен в историю чата."),
                        Map.entry("details", Map.of("taskId", "task-1"))
                )
                .doesNotContainKey("timestamp");
    }

    @Test
    void normalizesMissingValues() {
        assertThat(new AgentTaskBoardResultReentryTraceEvent(null, null, null).toMap())
                .containsExactly(
                        Map.entry("event", ""),
                        Map.entry("message", ""),
                        Map.entry("details", Map.of())
                );
    }

    @Test
    void redactsMessageAndDetailsBeforeExportingDirectReentryEvent() {
        String secret = "TOKEN_SECRET_TASKBOARD_REENTRY_EVENT_20260630";

        Map<String, Object> event = new AgentTaskBoardResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED,
                "task-board token=" + secret,
                Map.of(
                        "workerId", "worker token=" + secret,
                        "authorization", "Bearer " + secret,
                        "safeMetricCount", 3
                )
        ).toMap();

        assertThat(event.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event.get("event")).isEqualTo(AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED);
        assertThat(event.get("message").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(event.get("details")).isInstanceOf(Map.class);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("workerId").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("safeMetricCount")).isEqualTo(3);
        assertThatThrownBy(() -> event.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableDetails(details).put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<Object, Object> mutableDetails(Map<?, ?> details) {
        return (Map) details;
    }
}
