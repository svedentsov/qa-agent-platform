package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Типизированная модель события трассы для возврата результата доски задач в чат.
 */
record AgentTaskBoardResultReentryTrace(
        List<Map<String, Object>> existingTrace,
        AgentTask task,
        String workerId,
        AgentTaskExecutionResultPayload resultPayload,
        AgentContextReferences contextReferences
) {

    AgentTaskBoardResultReentryTrace {
        existingTrace = immutableTrace(existingTrace);
        contextReferences = contextReferences == null ? AgentContextReferences.empty() : contextReferences;
    }

    static AgentTaskBoardResultReentryTrace from(
            List<Map<String, Object>> existingTrace,
            AgentTask task,
            String workerId,
            AgentTaskExecutionResultPayload resultPayload,
            AgentContextReferences contextReferences
    ) {
        return new AgentTaskBoardResultReentryTrace(
                existingTrace,
                task,
                workerId,
                resultPayload,
                contextReferences
        );
    }

    List<Map<String, Object>> toTrace() {
        List<Map<String, Object>> trace = new ArrayList<>(existingTrace);
        trace.add(event());
        return List.copyOf(trace);
    }

    private static List<Map<String, Object>> immutableTrace(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
                .filter(event -> event != null)
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }

    private Map<String, Object> event() {
        return new AgentTaskBoardResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED,
                "Результат доски задач добавлен в историю чата.",
                details()
        ).toMap();
    }

    private Map<String, Object> details() {
        return new AgentTaskBoardResultReentryTraceDetails(
                task,
                workerId,
                resultPayload,
                contextReferences
        ).toMap();
    }
}
