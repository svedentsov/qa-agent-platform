package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

/**
 * Общие ключи временного основанного на {@code Map} контракта контекста агентской среды.
 *
 * <p>Новые сырые ключи должны появляться здесь только на период миграции агентской среды
 * от строковых {@code Map} к типизированным записям запроса и трассы.</p>
 */
public final class AgentRuntimeContextKeys {

    public static final String AGENT_RUNTIME_DECISION = "agentRuntimeDecision";
    public static final String RUNTIME_ARGUMENTS = "runtimeArguments";
    public static final String TASK_ID = "taskId";

    public static final String QUESTION = "question";
    public static final String CONTEXT = "context";
    public static final String QUERY = "query";
    public static final String SUBTASK = "subtask";
    public static final String ROUTE = "route";
    public static final String TYPE = "type";
    public static final String TARGET = "target";
    public static final String RATIONALE = "rationale";
    public static final String PARENT_EXECUTION_ID = "parentExecutionId";
    public static final String CHILD_EXECUTION_ID = "childExecutionId";
    public static final String PARENT_TRACE_ID = "parentTraceId";

    public static final String ROUTE_AGENT_RUNTIME_CALL_AGENT = "agent-runtime-call-agent";
    public static final String ROUTE_AGENT_RUNTIME_DELEGATED_SUBTASK = "agent-runtime-delegated-subtask";

    private AgentRuntimeContextKeys() {
    }
}
