package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Runtime Approval Runtime Context, передаваемый внутри контура утверждений agent runtime.
 */
final record AgentRuntimeApprovalRuntimeContext(Map<String, Object> values) {

    static final String REQUEST_SOURCE = "requestSource";
    static final String PARENT_EXECUTION_ID = "parentExecutionId";
    static final String CHILD_EXECUTION_ID = "childExecutionId";
    static final String PARENT_TRACE_ID = "parentTraceId";
    static final String SUBAGENT_TARGET = "subagentTarget";
    static final String SUBTASK = "subtask";
    static final String AGENT_RUNTIME_DELEGATED = "agentRuntimeDelegated";
    static final String AGENT_RUNTIME_DELEGATION_DEPTH = "agentRuntimeDelegationDepth";
    static final String AGENT_RUNTIME_MAX_DELEGATION_DEPTH = "agentRuntimeMaxDelegationDepth";
    static final String TASK_ID = "taskId";
    static final String AGENT_TASK_ID = "agentTaskId";
    static final String AGENT_TASK_BOARD_ID = "agentTaskBoardId";
    static final String AGENT_TASK_TRACE_ID = "agentTaskTraceId";
    static final String AGENT_TASK_ASSIGNED_AGENT = "agentTaskAssignedAgent";
    static final String AGENT_TASK_CAPABILITY_PROFILE = "agentTaskCapabilityProfile";

    private static final List<String> RESUME_KEYS = List.of(
            REQUEST_SOURCE,
            PARENT_EXECUTION_ID,
            CHILD_EXECUTION_ID,
            PARENT_TRACE_ID,
            SUBAGENT_TARGET,
            SUBTASK,
            AGENT_RUNTIME_DELEGATED,
            AGENT_RUNTIME_DELEGATION_DEPTH,
            AGENT_RUNTIME_MAX_DELEGATION_DEPTH,
            TASK_ID,
            AGENT_TASK_ID,
            AGENT_TASK_BOARD_ID,
            AGENT_TASK_TRACE_ID,
            AGENT_TASK_ASSIGNED_AGENT,
            AGENT_TASK_CAPABILITY_PROFILE,
            AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY,
            AgentTurnContextBuilder.RUNTIME_MODE_FINGERPRINT_KEY
    );

    AgentRuntimeApprovalRuntimeContext {
        values = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(values));
    }

    static AgentRuntimeApprovalRuntimeContext from(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return new AgentRuntimeApprovalRuntimeContext(Map.of());
        }
        Map<String, Object> context = new LinkedHashMap<>();
        for (String key : RESUME_KEYS) {
            Object value = state.context().payload().get(key);
            if (value != null) {
                context.put(key, value);
            }
        }
        AgentRuntimeApprovalExecutionPrincipal executionPrincipal =
                AgentRuntimeApprovalExecutionPrincipal.from(state);
        if (executionPrincipal.present()) {
            context.put(AgentRuntimeApprovalExecutionPrincipal.CONTEXT_KEY, executionPrincipal.toMap());
        }
        return new AgentRuntimeApprovalRuntimeContext(context);
    }

    boolean isEmpty() {
        return values.isEmpty();
    }

    Map<String, Object> toMap() {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }
}
