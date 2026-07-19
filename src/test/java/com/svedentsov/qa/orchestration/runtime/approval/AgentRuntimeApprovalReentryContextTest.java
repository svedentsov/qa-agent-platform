package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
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
        assertThat(context.runtimeCorrelation()).isNull();
        assertThat(context.evidenceIds()).isEmpty();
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
        assertThat(context.runtimeCorrelation()).isNull();
        assertThat(context.childContext()).isTrue();
    }

    @Test
    void exposesOnlyAuthoritativePersistedRuntimeCorrelation() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();

        AgentRuntimeApprovalReentryContext context = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of(
                        "sessionId", sessionId.toString(),
                        "taskId", taskId.toString(),
                        "runtimeCorrelation", Map.of(
                                "sessionId", sessionId.toString(),
                                "branchId", branchId.toString(),
                                "turnId", turnId.toString(),
                                "taskId", taskId.toString(),
                                "runId", runId.toString(),
                                "executionId", executionId.toString(),
                                "toolCallId", toolCallId.toString()
                        )
                )
        ), null);

        assertThat(context.runtimeCorrelation()).isNotNull();
        assertThat(context.runtimeCorrelation().sessionId()).isEqualTo(sessionId);
        assertThat(context.runtimeCorrelation().branchId()).isEqualTo(branchId);
        assertThat(context.runtimeCorrelation().turnId()).isEqualTo(turnId);
        assertThat(context.runtimeCorrelation().taskId()).isEqualTo(taskId);
        assertThat(context.runtimeCorrelation().runId()).isEqualTo(runId);
        assertThat(context.runtimeCorrelation().executionId()).isEqualTo(executionId);
        assertThat(context.runtimeCorrelation().toolCallId()).isEqualTo(toolCallId);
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

    @Test
    void rejectsMalformedContextPacketAndEvidenceCollection() {
        assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(
                Map.of("agentRuntimeContextPacket", "not-an-object"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ContextPacket must be a JSON object");
        assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(
                Map.of("agentRuntimeContextPacket", Map.of("evidence", "not-an-array")), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidence must be an array");
        assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(
                Map.of("agentRuntimeContextPacket", Map.of("evidence", List.of("not-an-object"))), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidence entry must be an object");
    }

    @Test
    void rejectsMissingInvalidAndDuplicateEvidenceIds() {
        assertThatThrownBy(() -> contextWithEvidence(Map.of("source", "missing-id")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidence.evidenceId is required");
        assertThatThrownBy(() -> contextWithEvidence(Map.of("evidenceId", "not-a-uuid")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidence.evidenceId must be UUID");

        UUID duplicate = UUID.randomUUID();
        assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(Map.of(
                "agentRuntimeContextPacket", Map.of("evidence", List.of(
                        Map.of("evidenceId", duplicate),
                        Map.of("evidenceId", duplicate.toString())
                ))
        ), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate evidenceId");
    }

    @Test
    void acceptsUuidEvidenceAndExposesEmptyAndNonChildFallbacks() {
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeApprovalReentryContext populated = contextWithEvidence(Map.of("evidenceId", evidenceId));
        AgentRuntimeApprovalReentryContext empty = AgentRuntimeApprovalReentryContext.from(Map.of(
                "fallback", "root-value",
                "resume", Map.of("runtimeContext", Map.of("subagentTarget", "runtime-target"))
        ), null);

        assertThat(populated.evidenceIds()).containsExactly(evidenceId);
        assertThat(empty.value("fallback")).isEqualTo("root-value");
        assertThat(empty.traceTarget()).isEqualTo("runtime-target");
        assertThat(empty.runtimeRaw("missing")).isNull();
        assertThat(empty.childContext()).isFalse();
    }

    @Test
    void validatesEveryContextPacketCorrelationCoordinate() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();
        Map<String, Object> correlation = correlation(
                sessionId, branchId, turnId, taskId, runId, toolCallId);
        Map<String, Object> packet = packet(
                sessionId, branchId, turnId, taskId, runId, toolCallId);

        AgentRuntimeApprovalReentryContext valid = AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of("runtimeCorrelation", correlation),
                "agentRuntimeContextPacket", packet
        ), null);
        assertThat(valid.runtimeCorrelation()).isNotNull();

        for (String key : List.of(
                "sessionId", "branchId", "turnId", "taskId", "parentRunId", "parentToolCallId")) {
            Map<String, Object> mismatched = new LinkedHashMap<>(packet);
            mismatched.put(key, UUID.randomUUID().toString());
            assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(Map.of(
                    "resume", Map.of("runtimeCorrelation", correlation),
                    "agentRuntimeContextPacket", mismatched
            ), null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("coordinate " + key + " does not match");
        }
    }

    @Test
    void requiresValidPacketCoordinatesButAllowsAbsentOptionalToolCall() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Map<String, Object> correlation = correlation(sessionId, branchId, turnId, taskId, runId, null);
        Map<String, Object> packet = packet(sessionId, branchId, turnId, taskId, runId, null);

        assertThat(AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of("runtimeCorrelation", correlation),
                "agentRuntimeContextPacket", packet
        ), null).runtimeCorrelation().toolCallId()).isNull();

        Map<String, Object> missing = new LinkedHashMap<>(packet);
        missing.remove("sessionId");
        assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of("runtimeCorrelation", correlation),
                "agentRuntimeContextPacket", missing
        ), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ContextPacket.sessionId is required");

        Map<String, Object> invalid = new LinkedHashMap<>(packet);
        invalid.put("sessionId", "invalid");
        assertThatThrownBy(() -> AgentRuntimeApprovalReentryContext.from(Map.of(
                "resume", Map.of("runtimeCorrelation", correlation),
                "agentRuntimeContextPacket", invalid
        ), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ContextPacket.sessionId must be UUID");
    }

    private AgentRuntimeApprovalReentryContext contextWithEvidence(Map<String, Object> evidence) {
        return AgentRuntimeApprovalReentryContext.from(Map.of(
                "agentRuntimeContextPacket", Map.of("evidence", List.of(evidence))
        ), null);
    }

    private Map<String, Object> correlation(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            UUID runId,
            UUID toolCallId
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sessionId", sessionId);
        result.put("branchId", branchId.toString());
        result.put("turnId", turnId);
        result.put("taskId", taskId.toString());
        result.put("runId", runId);
        if (toolCallId != null) {
            result.put("toolCallId", toolCallId.toString());
        }
        return result;
    }

    private Map<String, Object> packet(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            UUID runId,
            UUID toolCallId
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sessionId", sessionId.toString());
        result.put("branchId", branchId);
        result.put("turnId", turnId.toString());
        result.put("taskId", taskId);
        result.put("parentRunId", runId.toString());
        if (toolCallId != null) {
            result.put("parentToolCallId", toolCallId);
        }
        return result;
    }
}
