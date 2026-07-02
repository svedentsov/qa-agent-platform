package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalResumedContextPayloadTest {

    @Test
    void buildsAuthoritativeApprovalResumePayloadOverArgumentsAndRuntimeContext() {
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "resume", Map.of(
                        "arguments", arguments(),
                        "runtimeContext", runtimeContext(),
                        "sideEffectCheckpoint", Map.of(
                                "checkpointId", "checkpoint-1",
                                "storage", "durable-approval-context"
                        )
                )
        ));
        PendingApproval approval = PendingApproval.builder()
                .id("approval-1")
                .approvedBy("reviewer-1")
                .build();

        Map<String, Object> payload = AgentRuntimeApprovalResumedContextPayload
                .from(context, approval)
                .toMap();

        assertThat(payload)
                .containsEntry("query", "run approved action")
                .containsEntry("parentExecutionId", "runtime-parent")
                .containsEntry("approvalId", "approval-1")
                .containsEntry("agentRuntimeApprovalResume", true)
                .containsEntry("approvedBy", "reviewer-1")
                .containsEntry("sideEffectCheckpointId", "checkpoint-1")
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointSource", "durable-approval-context")
                .containsKey("sideEffectCheckpoint");
        assertThat(payload)
                .doesNotContainEntry("approvalId", "argument-approval")
                .doesNotContainEntry("approvalId", "runtime-approval")
                .doesNotContainEntry("agentRuntimeApprovalResume", false)
                .doesNotContainEntry("approvedBy", "runtime-user")
                .doesNotContainEntry("sideEffectCheckpointId", "runtime-checkpoint")
                .doesNotContainEntry("parentExecutionId", "argument-parent");
    }

    @Test
    void usesPendingApprovalContextAsDefaultCheckpointSource() {
        AgentRuntimeApprovalResumeContext context = AgentRuntimeApprovalResumeContext.from(Map.of(
                "resume", Map.of(
                        "sideEffectCheckpoint", Map.of("checkpointId", "checkpoint-2")
                )
        ));

        Map<String, Object> payload = AgentRuntimeApprovalResumedContextPayload
                .from(context, null)
                .toMap();

        assertThat(payload)
                .containsEntry("approvalId", null)
                .containsEntry("agentRuntimeApprovalResume", true)
                .containsEntry("approvedBy", null)
                .containsEntry("sideEffectCheckpointId", "checkpoint-2")
                .containsEntry("sideEffectCheckpointSource", "pending_approvals.context");
    }

    @Test
    void rejectsSideEffectCheckpointWithoutCheckpointId() {
        Map<String, Object> checkpointWithoutId = Map.of("storage", "durable-approval-context");

        assertThatThrownBy(() -> new AgentRuntimeApprovalResumePayload(
                null,
                null,
                null,
                null,
                checkpointWithoutId
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Контрольная точка побочного эффекта должна содержать checkpointId.");
        assertThatThrownBy(() -> new AgentRuntimeApprovalResumedContextPayload(
                Map.of(),
                Map.of(),
                "approval-4",
                "reviewer-4",
                checkpointWithoutId
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Контрольная точка побочного эффекта должна содержать checkpointId.");
    }

    @Test
    void snapshotsNestedResumePartsAndExportsImmutablePayload() {
        Map<String, Object> nestedArgument = new LinkedHashMap<>();
        nestedArgument.put("status", "initial-argument");
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("nestedArgument", nestedArgument);
        Map<String, Object> nestedContext = new LinkedHashMap<>();
        nestedContext.put("status", "initial-context");
        Map<String, Object> runtimeContext = new LinkedHashMap<>();
        runtimeContext.put("nestedContext", nestedContext);
        Map<String, Object> nestedCheckpoint = new LinkedHashMap<>();
        nestedCheckpoint.put("status", "initial-checkpoint");
        Map<String, Object> sideEffectCheckpoint = new LinkedHashMap<>();
        sideEffectCheckpoint.put("checkpointId", "checkpoint-3");
        sideEffectCheckpoint.put("nestedCheckpoint", nestedCheckpoint);

        AgentRuntimeApprovalResumedContextPayload resumed = new AgentRuntimeApprovalResumedContextPayload(
                arguments,
                runtimeContext,
                "approval-3",
                "reviewer-3",
                sideEffectCheckpoint
        );
        nestedArgument.put("status", "mutated-argument");
        nestedContext.put("status", "mutated-context");
        nestedCheckpoint.put("status", "mutated-checkpoint");

        Map<String, Object> payload = resumed.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedArgument = (Map<String, Object>) payload.get("nestedArgument");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedContext = (Map<String, Object>) payload.get("nestedContext");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedCheckpoint = (Map<String, Object>) payload.get("sideEffectCheckpoint");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNestedCheckpoint = (Map<String, Object>) exportedCheckpoint.get("nestedCheckpoint");
        assertThat(exportedArgument).containsEntry("status", "initial-argument");
        assertThat(exportedContext).containsEntry("status", "initial-context");
        assertThat(exportedNestedCheckpoint).containsEntry("status", "initial-checkpoint");
        assertThatThrownBy(() -> payload.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedArgument.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedContext.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNestedCheckpoint.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private Map<String, Object> arguments() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", "run approved action");
        arguments.put("approvalId", "argument-approval");
        arguments.put("agentRuntimeApprovalResume", false);
        arguments.put("approvedBy", "argument-user");
        arguments.put("sideEffectCheckpointId", "argument-checkpoint");
        arguments.put("parentExecutionId", "argument-parent");
        return arguments;
    }

    private Map<String, Object> runtimeContext() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("approvalId", "runtime-approval");
        context.put("agentRuntimeApprovalResume", false);
        context.put("approvedBy", "runtime-user");
        context.put("sideEffectCheckpointId", "runtime-checkpoint");
        context.put("parentExecutionId", "runtime-parent");
        return context;
    }
}
