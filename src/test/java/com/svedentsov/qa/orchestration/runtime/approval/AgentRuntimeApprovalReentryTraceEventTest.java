package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeApprovalReentryTraceEventTest {

    @Test
    void childApprovedResultKeepsExistingTraceContract() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        PendingApproval approval = approval(ApprovalStatus.APPROVED);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "subagent:gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("zeta", true, "alpha", true)
        );
        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "DELEGATE_TASK",
                        "target", "gated-agent",
                        "runtimeContext", Map.of(
                                "parentExecutionId", parentExecutionId.toString(),
                                "childExecutionId", childExecutionId.toString(),
                                "subagentTarget", "gated-agent"
                        )
                )
        ), execution);

        List<Map<String, Object>> trace = new AgentRuntimeApprovalReentryTraceEvent(approval, execution, context, false)
                .toTrace();

        assertThat(trace).hasSize(1);
        assertThat(new ArrayList<>(trace.getFirst().keySet())).containsExactly("event", "message", "details");
        assertThat(trace.getFirst())
                .containsEntry("event", AgentRuntimeTraceEvent.AGENT_CHILD_APPROVAL_RESULT_REENTERED)
                .containsEntry("message", "Результат подтвержденного выполнения агентского режима добавлен в историю чата.");
        Map<?, ?> details = (Map<?, ?>) trace.getFirst().get("details");
        assertThat(details.get("approvalId")).isEqualTo("approval-1");
        assertThat(details.get("actionToApprove")).isEqualTo("DELEGATE_TASK gated-agent");
        assertThat(details.get("approvalStatus")).isEqualTo("APPROVED");
        assertThat(details.get("decisionType")).isEqualTo("DELEGATE_TASK");
        assertThat(details.get("target")).isEqualTo("gated-agent");
        assertThat(details.get("reentered")).isEqualTo(true);
        assertThat(details.get("immutable")).isEqualTo(true);
        assertThat(details.get("childApproval")).isEqualTo(true);
        assertThat(details.get("parentExecutionId")).isEqualTo(parentExecutionId.toString());
        assertThat(details.get("childExecutionId")).isEqualTo(childExecutionId.toString());
        assertThat(details.get("subagentTarget")).isEqualTo("gated-agent");
        assertThat(details.get("executionCapabilityName")).isEqualTo("subagent:gated-agent");
        assertThat(details.get("executionStatus")).isEqualTo("SUCCESS");
        assertThat(details.get("executionSummaryLength")).isEqualTo(6);
        assertThat(details.get("executionDetailKeys")).isEqualTo(List.of("alpha", "zeta"));
    }

    @Test
    void rootRejectedResultKeepsExistingTraceContractWithoutExecutionDetails() {
        PendingApproval approval = approval(ApprovalStatus.REJECTED);
        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "MEMORY_PROPOSE",
                        "target", "memory"
                )
        ), null);

        List<Map<String, Object>> trace = new AgentRuntimeApprovalReentryTraceEvent(approval, null, context, true)
                .toTrace();

        assertThat(trace.getFirst())
                .containsEntry("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_REJECTED_REENTERED)
                .containsEntry("message", "Отклонение подтверждения агентского режима добавлено в историю чата.");
        Map<?, ?> details = (Map<?, ?>) trace.getFirst().get("details");
        assertThat(details.get("approvalId")).isEqualTo("approval-1");
        assertThat(details.get("approvalStatus")).isEqualTo("REJECTED");
        assertThat(details.get("decisionType")).isEqualTo("MEMORY_PROPOSE");
        assertThat(details.get("target")).isEqualTo("memory");
        assertThat(details.get("childApproval")).isEqualTo(false);
        assertThat(details.containsKey("executionCapabilityName")).isFalse();
        assertThat(details.containsKey("executionStatus")).isFalse();
        assertThat(details.containsKey("executionDetailKeys")).isFalse();
    }

    @Test
    void detailsRecordKeepsStableTraceShapeWithoutExecution() {
        PendingApproval approval = approval(ApprovalStatus.APPROVED);
        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "SKILL_UPDATE_PROPOSE",
                        "target", "skill",
                        "runtimeContext", Map.of("parentTraceId", "trace-1")
                )
        ), null);

        Map<String, Object> details = new AgentRuntimeApprovalReentryTraceDetails(approval, null, context)
                .toMap();

        assertThat(details)
                .containsEntry("approvalId", "approval-1")
                .containsEntry("actionToApprove", "DELEGATE_TASK gated-agent")
                .containsEntry("approvalStatus", "APPROVED")
                .containsEntry("decisionType", "SKILL_UPDATE_PROPOSE")
                .containsEntry("target", "skill")
                .containsEntry("reentered", true)
                .containsEntry("immutable", true)
                .containsEntry("childApproval", false)
                .containsEntry("parentTraceId", "trace-1");
        assertThat(details).doesNotContainKeys(
                "executionCapabilityName",
                "executionStatus",
                "executionSummaryLength",
                "executionDetailKeys"
        );
    }

    @Test
    void redactsApprovalActionAndTargetBeforeExportingReentryTrace() {
        String secret = "TOKEN_SECRET_APPROVAL_REENTRY_TRACE_20260630";
        PendingApproval approval = approval(ApprovalStatus.APPROVED);
        approval.setActionToApprove("DELEGATE_TASK gated-agent token=" + secret);
        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "decisionType", "DELEGATE_TASK",
                        "target", "gated-agent token=" + secret,
                        "runtimeContext", Map.of(
                                "subagentTarget", "gated-agent token=" + secret,
                                "agentRuntimeDelegated", true
                        )
                )
        ), null);

        List<Map<String, Object>> trace = new AgentRuntimeApprovalReentryTraceEvent(approval, null, context, false)
                .toTrace();

        String exported = trace.toString();
        assertThat(exported)
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        Map<?, ?> details = (Map<?, ?>) trace.getFirst().get("details");
        assertThat(details.get("actionToApprove").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("target").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("subagentTarget").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    private PendingApproval approval(ApprovalStatus status) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id("approval-1")
                .actionToApprove("DELEGATE_TASK gated-agent")
                .status(status)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .build();
    }
}
