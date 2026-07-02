package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали события трассы для возврата результата подтверждения/отклонения в чат.
 */
record AgentRuntimeApprovalReentryTraceDetails(
        PendingApproval approval,
        AgentRuntimeObservation execution,
        AgentRuntimeApprovalReentryContext reentryContext
) {

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("approvalId", approval == null ? null : approval.getId());
        details.put("actionToApprove", approval == null ? null : approval.getActionToApprove());
        details.put("approvalStatus", approval == null || approval.getStatus() == null ? null : approval.getStatus().name());
        details.put("decisionType", resumeValue("decisionType"));
        details.put("target", traceTarget());
        details.put("reentered", true);
        details.put("immutable", true);
        details.put("childApproval", childContext());
        putIfPresent(details, "parentExecutionId", runtimeRaw("parentExecutionId"));
        putIfPresent(details, "childExecutionId", runtimeRaw("childExecutionId"));
        putIfPresent(details, "parentTraceId", runtimeRaw("parentTraceId"));
        putIfPresent(details, "subagentTarget", runtimeRaw("subagentTarget"));
        if (execution != null) {
            details.put("executionCapabilityName", execution.capabilityName());
            details.put("executionStatus", execution.status() == null ? null : execution.status().name());
            details.put("executionSummaryLength", length(execution.summary()));
            details.put("executionDetailKeys", execution.details().keySet().stream().sorted().toList());
        }
        return AgentRuntimeRedactor.redactNullableMap(details);
    }

    private void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private String resumeValue(String key) {
        return reentryContext == null ? null : reentryContext.resumeValue(key);
    }

    private String traceTarget() {
        return reentryContext == null ? null : reentryContext.traceTarget();
    }

    private boolean childContext() {
        return reentryContext != null && reentryContext.childContext();
    }

    private Object runtimeRaw(String key) {
        return reentryContext == null ? null : reentryContext.runtimeRaw(key);
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
