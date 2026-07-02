package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalReentryContextTest {

    @Test
    void enrichesRuntimeContextFromExecutionDetailsWithoutOverwritingExistingValues() {
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "subagent:gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of(
                        "parentExecutionId", "parent-from-execution",
                        "childExecutionId", "child-from-execution",
                        "target", "target-from-execution"
                )
        );

        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "sessionId", "root-session",
                "resume", Map.of(
                        "target", "resume-target",
                        "taskId", "task-from-resume",
                        "runtimeContext", Map.of(
                                "parentExecutionId", "parent-from-resume",
                                "agentRuntimeDelegated", true
                        )
                )
        ), execution);

        assertThat(context.value("sessionId")).isEqualTo("root-session");
        assertThat(context.traceTarget()).isEqualTo("resume-target");
        assertThat(context.runtimeValue("parentExecutionId")).isEqualTo("parent-from-resume");
        assertThat(context.runtimeValue("childExecutionId")).isEqualTo("child-from-execution");
        assertThat(context.runtimeValue("subagentTarget")).isEqualTo("target-from-execution");
        assertThat(context.executionIdValue()).isEqualTo("child-from-execution");
        assertThat(context.sessionId()).isNull();
        assertThat(context.executionId()).isNull();
        assertThat(context.childContext()).isTrue();
    }

    @Test
    void enrichesBlankRuntimeContextValuesFromExecutionDetails() {
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "subagent:gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of(
                        "parentExecutionId", "parent-from-execution",
                        "childExecutionId", "child-from-execution",
                        "target", "target-from-execution"
                )
        );

        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "target", "resume-target",
                        "taskId", "task-from-resume",
                        "runtimeContext", Map.of(
                                "parentExecutionId", " ",
                                "childExecutionId", "",
                                "subagentTarget", "\t"
                        )
                )
        ), execution);

        assertThat(context.runtimeValue("parentExecutionId")).isEqualTo("parent-from-execution");
        assertThat(context.runtimeValue("childExecutionId")).isEqualTo("child-from-execution");
        assertThat(context.runtimeValue("subagentTarget")).isEqualTo("target-from-execution");
        assertThat(context.executionIdValue()).isEqualTo("child-from-execution");
        assertThat(context.childContext()).isTrue();
    }

    @Test
    void exposesNormalizedSessionAndExecutionIds() {
        UUID sessionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();

        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "sessionId", sessionId.toString(),
                        "taskId", UUID.randomUUID().toString(),
                        "runtimeContext", Map.of("childExecutionId", childExecutionId.toString())
                )
        ), null);

        assertThat(context.sessionId()).isEqualTo(sessionId);
        assertThat(context.executionId()).isEqualTo(childExecutionId);
    }

    @Test
    void effectiveRuntimeContextKeepsPersistedValuesAndDoesNotMutateInput() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> persisted = new LinkedHashMap<>();
        persisted.put("parentExecutionId", "parent-from-persisted");
        persisted.put("childExecutionId", " ");
        persisted.put("subagentTarget", "");
        persisted.put("executionCapabilityName", "persisted-capability");
        persisted.put("approvalMetadata", nested);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "subagent:gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of(
                        "parentExecutionId", "parent-from-execution",
                        "childExecutionId", "child-from-execution",
                        "parentTraceId", "trace-from-execution",
                        "target", "target-from-execution"
                )
        );

        Map<String, Object> effective = new AgentRuntimeApprovalEffectiveRuntimeContext(persisted, execution)
                .toMap();
        nested.put("status", "mutated");

        assertThat(effective)
                .containsEntry("parentExecutionId", "parent-from-persisted")
                .containsEntry("childExecutionId", "child-from-execution")
                .containsEntry("parentTraceId", "trace-from-execution")
                .containsEntry("subagentTarget", "target-from-execution")
                .containsEntry("executionCapabilityName", "persisted-capability");
        @SuppressWarnings("unchecked")
        Map<String, Object> approvalMetadata = (Map<String, Object>) effective.get("approvalMetadata");
        assertThat(approvalMetadata).containsEntry("status", "initial");
        assertThatThrownBy(() -> effective.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> approvalMetadata.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(persisted)
                .containsEntry("childExecutionId", " ")
                .containsEntry("subagentTarget", "")
                .doesNotContainKeys("parentTraceId");
    }
}
