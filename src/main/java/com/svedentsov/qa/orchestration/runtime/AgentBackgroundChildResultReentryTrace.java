package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель события трассы для возврата результата фонового дочернего запуска в чат.
 */
record AgentBackgroundChildResultReentryTrace(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        UUID childExecutionId,
        UUID asyncDelegationHandleId,
        String target,
        AgentRuntimeObservation observation,
        AgentBackgroundChildResultReentryPayload payload
) {

    AgentBackgroundChildResultReentryTrace {
        payload = payload == null ? AgentBackgroundChildResultReentryPayload.from(decision, observation) : payload;
    }

    static AgentBackgroundChildResultReentryTrace from(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            UUID asyncDelegationHandleId,
            String target,
            AgentRuntimeObservation observation,
            AgentBackgroundChildResultReentryPayload payload
    ) {
        return new AgentBackgroundChildResultReentryTrace(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                asyncDelegationHandleId,
                target,
                observation,
                payload
        );
    }

    List<Map<String, Object>> toTrace() {
        List<Map<String, Object>> trace = new ArrayList<>();
        trace.addAll(AgentBackgroundChildTraceItems.fromObservation(observation));
        trace.add(event());
        return List.copyOf(trace);
    }

    private Map<String, Object> event() {
        return new AgentBackgroundChildResultReentryTraceEvent(
                AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED,
                "Результат фоновой дочерней задачи добавлен в историю чата.",
                details()
        ).toMap();
    }

    private Map<String, Object> details() {
        return new AgentBackgroundChildResultReentryTraceDetails(
                state,
                parentExecutionId,
                childExecutionId,
                asyncDelegationHandleId,
                target,
                observation,
                payload
        ).toMap();
    }
}
