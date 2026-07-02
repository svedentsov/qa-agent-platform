package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель синтетической траектории дочерней агентской среды.
 */
record AgentChildTrajectoryTrace(
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        String parentTraceId,
        String subtask,
        int inputRefCount,
        AgentRuntimeObservation observation,
        boolean hasVerifiableHandle,
        List<String> verifiableHandleKeys
) {

    AgentChildTrajectoryTrace {
        subtask = subtask == null ? "" : subtask;
        inputRefCount = Math.max(0, inputRefCount);
        verifiableHandleKeys = List.copyOf(verifiableHandleKeys == null ? List.of() : verifiableHandleKeys);
    }

    static AgentChildTrajectoryTrace from(
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            AgentRuntimeObservation observation,
            String subtask,
            int inputRefCount,
            boolean hasVerifiableHandle,
            List<String> verifiableHandleKeys
    ) {
        return new AgentChildTrajectoryTrace(
                target,
                parentExecutionId,
                childExecutionId,
                parentTraceId(state),
                subtask,
                inputRefCount,
                observation,
                hasVerifiableHandle,
                verifiableHandleKeys
        );
    }

    List<Map<String, Object>> toTrace() {
        return List.of(
                event(
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_STARTED,
                        "Выполнение делегированного дочернего агента запущено.",
                        startedDetails()
                ),
                event(
                        AgentRuntimeTraceEvent.childRuntimeResultEvent(observation),
                        "Выполнение делегированного дочернего агента завершено.",
                        resultDetails()
                )
        );
    }

    private Map<String, Object> startedDetails() {
        Map<String, Object> details = commonDetails();
        details.put(AgentRuntimeContextKeys.PARENT_TRACE_ID, parentTraceId);
        details.put("subtaskLength", subtask.length());
        details.put("inputRefCount", inputRefCount);
        return details;
    }

    private Map<String, Object> resultDetails() {
        Map<String, Object> details = commonDetails();
        details.put("status", observation == null || observation.status() == null ? "" : observation.status().name());
        details.put("summaryLength", observation == null ? 0 : length(observation.summary()));
        details.put("detailKeys", observation == null ? List.of() : observation.details().keySet().stream().sorted().toList());
        details.put("hasVerifiableHandle", hasVerifiableHandle);
        details.put("verifiableHandleKeys", verifiableHandleKeys);
        return details;
    }

    private Map<String, Object> commonDetails() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        details.put("syntheticChildTrajectory", true);
        details.put("childRole", AgentDelegationPolicy.ROLE_LEAF);
        details.put("childToolsetProfile", "read_only_child");
        return details;
    }

    private Map<String, Object> event(String eventName, String message, Map<String, Object> details) {
        return new AgentChildTrajectoryTraceEvent(eventName, message, details).toMap();
    }

    private static String parentTraceId(AgentRuntimeState state) {
        return state == null || state.context() == null ? null : state.context().traceId();
    }

    private String id(UUID value) {
        return value == null ? "" : value.toString();
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
