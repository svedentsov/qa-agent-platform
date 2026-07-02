package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали события трассы для возврата результата исполнителя доски задач в чат.
 */
record AgentTaskBoardResultReentryTraceDetails(
        AgentTask task,
        String workerId,
        AgentTaskExecutionResultPayload resultPayload,
        AgentContextReferences contextReferences
) {

    AgentTaskBoardResultReentryTraceDetails {
        contextReferences = contextReferences == null ? AgentContextReferences.empty() : contextReferences;
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskId", task == null || task.getId() == null ? null : task.getId().toString());
        details.put("boardId", task == null || task.getBoardId() == null ? null : task.getBoardId().toString());
        details.put("workerId", workerId);
        details.put("status", status());
        details.put("immutable", true);
        details.put("agentContextReferences", contextReferences.toTraceDetails());
        details.put("contextReferenceSetHash", contextReferences.referenceSetHash());
        details.put("contextReferenceCount", contextReferences.referenceCount());
        details.put("contextReferencesRawContentIncluded", false);
        return AgentRuntimeRedactor.redactNullableMap(details);
    }

    private String status() {
        return resultPayload == null ? "SUCCEEDED" : resultPayload.statusOrSucceeded();
    }
}
