package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.agent.AgentContext;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированный сборщик итогового контекста агентской среды для выполнения задачи доски.
 */
record AgentTaskRuntimeContextPayload(
        AgentContext baseContext,
        AgentTaskRuntimeContextMetadata metadata
) {

    static AgentTaskRuntimeContextPayload from(
            AgentContext baseContext,
            AgentTask task,
            String workerId,
            AgentTaskInputPayload inputPayload
    ) {
        return new AgentTaskRuntimeContextPayload(
                baseContext,
                AgentTaskRuntimeContextMetadata.from(task, workerId, inputPayload)
        );
    }

    static AgentTaskRuntimeContextPayload from(AgentContext baseContext, AgentTask task, String workerId) {
        return from(baseContext, task, workerId, AgentTaskInputPayload.fromApi(Map.of()));
    }

    AgentContext toAgentContext() {
        Map<String, Object> payload = new LinkedHashMap<>(
                baseContext == null || baseContext.payload() == null ? Map.of() : baseContext.payload()
        );
        payload.putAll(metadata == null ? Map.of() : metadata.toMap());
        return new AgentContext(
                baseContext == null ? null : baseContext.sessionId(),
                baseContext == null ? null : baseContext.traceId(),
                payload
        );
    }
}
