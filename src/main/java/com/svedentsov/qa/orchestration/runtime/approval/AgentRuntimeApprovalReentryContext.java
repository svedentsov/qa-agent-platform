package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import java.util.Map;
import java.util.UUID;

/**
 * Типизированное представление persisted JSON-контекста для возврата результата подтверждения в чат.
 */
final record AgentRuntimeApprovalReentryContext(
        Map<String, Object> context,
        Map<String, Object> resume,
        Map<String, Object> runtimeContext
) {

    private static final String RESUME_KEY = "resume";
    private static final String RUNTIME_CONTEXT_KEY = "runtimeContext";

    static AgentRuntimeApprovalReentryContext from(Map<String, Object> context, AgentRuntimeObservation execution) {
        Map<String, Object> root = AgentRuntimeApprovalContextValues.mapValue(context);
        Map<String, Object> resume = AgentRuntimeApprovalContextValues.mapValue(root.get(RESUME_KEY));
        Map<String, Object> runtimeContext = AgentRuntimeApprovalContextValues.mapValue(resume.get(RUNTIME_CONTEXT_KEY));
        Map<String, Object> effectiveRuntime = new AgentRuntimeApprovalEffectiveRuntimeContext(runtimeContext, execution)
                .toMap();
        return new AgentRuntimeApprovalReentryContext(root, resume, effectiveRuntime);
    }

    String value(String key) {
        return AgentRuntimeApprovalContextValues.firstNonBlank(resumeValue(key), contextValue(key));
    }

    String resumeValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(resume.get(key));
    }

    String runtimeValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(runtimeContext.get(key));
    }

    Object runtimeRaw(String key) {
        return runtimeContext.get(key);
    }

    UUID sessionId() {
        return uuidValue(value("sessionId"));
    }

    UUID executionId() {
        return uuidValue(executionIdValue());
    }

    String executionIdValue() {
        return AgentRuntimeApprovalContextValues.firstNonBlank(runtimeValue("childExecutionId"), resumeValue("taskId"));
    }

    String traceTarget() {
        return AgentRuntimeApprovalContextValues.firstNonBlank(resumeValue("target"), runtimeValue("subagentTarget"));
    }

    boolean childContext() {
        return hasText(runtimeValue("childExecutionId"))
                || hasText(runtimeValue("parentExecutionId"))
                || Boolean.parseBoolean(runtimeValue("agentRuntimeDelegated"));
    }

    private String contextValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(context.get(key));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static UUID uuidValue(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
