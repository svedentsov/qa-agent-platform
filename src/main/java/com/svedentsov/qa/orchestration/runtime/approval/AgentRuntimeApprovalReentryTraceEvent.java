package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;

import java.util.List;
import java.util.Map;

/**
 * Событие трассы для возврата результата подтверждения или отклонения обратно в историю чата.
 */
record AgentRuntimeApprovalReentryTraceEvent(
        PendingApproval approval,
        AgentRuntimeObservation execution,
        AgentRuntimeApprovalReentryContext reentryContext,
        boolean rejected
) {

    List<Map<String, Object>> toTrace() {
        return List.of(new AgentRuntimeApprovalReentryTraceItem(
                eventName(),
                message(),
                details()
        ).toMap());
    }

    private String eventName() {
        if (reentryContext.childContext()) {
            return rejected
                    ? AgentRuntimeTraceEvent.AGENT_CHILD_APPROVAL_REJECTED_REENTERED
                    : AgentRuntimeTraceEvent.AGENT_CHILD_APPROVAL_RESULT_REENTERED;
        }
        return rejected
                ? AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_REJECTED_REENTERED
                : AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_RESULT_REENTERED;
    }

    private String message() {
        return rejected
                ? "Отклонение подтверждения агентского режима добавлено в историю чата."
                : "Результат подтвержденного выполнения агентского режима добавлен в историю чата.";
    }

    private Map<String, Object> details() {
        return new AgentRuntimeApprovalReentryTraceDetails(approval, execution, reentryContext).toMap();
    }
}
