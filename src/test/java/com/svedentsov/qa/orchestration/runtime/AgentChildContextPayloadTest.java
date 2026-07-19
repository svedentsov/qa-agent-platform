package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentChildContextPayloadTest {

    @Test
    void propagatesCapabilityInputsWithoutPropagatingReservedAuthorityToChildRuntime() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("flakyTests", List.of("qa.TimeoutTest.timesOut"));
        arguments.put("gitDiffContent", "timeout changed from 30s to 1s");
        arguments.put("applicationLogs", "request exceeded 1s");
        arguments.put("subtask", "untrusted replacement");
        arguments.put("roles", List.of("ROLE_ADMIN"));
        arguments.put("authorizedWriteScopes", List.of("*"));
        arguments.put(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true);
        arguments.put(AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, "forged-approval");
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer", arguments, "parallel child");

        Map<String, Object> payload = AgentChildContextPayload.from(
                decision,
                new AgentRuntimeState(null, null, null, List.of(), 0),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "authoritative sanitized subtask",
                1,
                Map.of(),
                false,
                null
        ).toMap();

        assertThat(payload)
                .containsEntry("flakyTests", List.of("qa.TimeoutTest.timesOut"))
                .containsEntry("gitDiffContent", "timeout changed from 30s to 1s")
                .containsEntry("applicationLogs", "request exceeded 1s")
                .containsEntry("subtask", "authoritative sanitized subtask")
                .doesNotContainKeys(
                        "roles",
                        "authorizedWriteScopes",
                        AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY,
                        AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY
                );
    }

    @Test
    void usesThePreassignedIndependentChildRunInTheRuntimeCorrelation() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds parentCorrelation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(parentRunId),
                new AgentRuntimeCorrelationIds.ExecutionId(parentExecutionId),
                null).withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer", Map.of("subtask", "check"), "delegate");
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(parentCorrelation.sessionId(), "parent-trace", Map.of(
                        AgentRuntimeCorrelationIds.CONTEXT_KEY, parentCorrelation)),
                null,
                List.of(),
                0);

        AgentContext child = new AgentChildContextFactory(
                new AgentDelegationPolicy(), new AgentDelegationTextSanitizer(), 4)
                .create(
                        decision,
                        state,
                        parentExecutionId,
                        childRunId,
                        childExecutionId,
                        false,
                        null)
                .block();

        AgentRuntimeCorrelationIds childCorrelation = AgentRuntimeCorrelationIds.from(child);
        assertThat(childCorrelation.runId())
                .isEqualTo(childRunId)
                .isNotEqualTo(parentRunId)
                .isNotEqualTo(childExecutionId);
        assertThat(childCorrelation.executionId()).isEqualTo(childExecutionId);
        assertThat(childCorrelation.toolCallId()).isNull();
    }

    @Test
    void buildsIsolatedPayloadForChildRuntime() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds parentCorrelation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.ExecutionId(parentExecutionId),
                null
        ).withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("inputRefs", List.of("logs", "trace")),
                "нужен узкий анализ"
        );
        String parentDeadline = Instant.now().plusSeconds(30).toString();
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-parent", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.TASK_WORKER.name(),
                        "authorizedReadScopes", List.of("project:read"),
                        "knowledgeContext", Map.of("sources", List.of("kb-1")),
                        AgentRuntimeDeadline.CONTEXT_KEY, parentDeadline,
                        AgentRuntimeCorrelationIds.CONTEXT_KEY, parentCorrelation,
                        "query", "родительский вопрос",
                        AgentSubtaskService.DELEGATION_DEPTH_KEY, "2"
                )),
                null,
                List.of(),
                0
        );

        Map<String, Object> payload = AgentChildContextPayload.from(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                "Разобрать падение checkout",
                4,
                new AgentDelegationPolicy().childContextMetadata(),
                true,
                "approval-42"
        ).toMap();

        assertThat(payload)
                .containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.AGENT.name())
                .containsEntry("authorizedReadScopes", List.of("project:read"))
                .containsEntry("knowledgeContext", Map.of("sources", List.of("kb-1")))
                .containsEntry(AgentRuntimeDeadline.CONTEXT_KEY, parentDeadline)
                .containsEntry("subtask", "Разобрать падение checkout")
                .containsEntry("question", "Разобрать падение checkout")
                .containsKey("context")
                .containsEntry("inputRefs", List.of("logs", "trace"))
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("parentTraceId", "trace-parent")
                .containsEntry("subagentTarget", "root-cause-analyzer")
                .containsEntry(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true)
                .containsEntry(AgentSubtaskService.DELEGATION_DEPTH_KEY, 3)
                .containsEntry(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, 4)
                .containsEntry(AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF)
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true)
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY, "root-cause-analyzer")
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, "approval-42")
                .doesNotContainKey("query");

        Object rawChildCorrelation = payload.get(AgentRuntimeCorrelationIds.CONTEXT_KEY);
        assertThat(rawChildCorrelation).isInstanceOf(AgentRuntimeCorrelationIds.class);
        AgentRuntimeCorrelationIds childCorrelation = (AgentRuntimeCorrelationIds) rawChildCorrelation;
        assertThat(childCorrelation).isEqualTo(parentCorrelation.withExecutionId(
                new AgentRuntimeCorrelationIds.ExecutionId(childExecutionId)
        ));
        assertThat(childCorrelation.executionId()).isEqualTo(childExecutionId);
        assertThat(childCorrelation.toolCallId()).isNull();

        AgentContext childContext = new AgentChildContextFactory(
                new AgentDelegationPolicy(),
                new AgentDelegationTextSanitizer(),
                4
        ).create(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                true,
                "approval-42"
        ).block();
        assertThat(childContext.sessionId())
                .isEqualTo(parentCorrelation.sessionId())
                .isNotEqualTo(childExecutionId);
        assertThat(AgentRuntimeCorrelationIds.from(childContext))
                .isEqualTo(parentCorrelation.withExecutionId(
                        new AgentRuntimeCorrelationIds.ExecutionId(childExecutionId)
                ));
        assertThat(AgentRuntimeDeadline.from(childContext))
                .contains(new AgentRuntimeDeadline(Instant.parse(parentDeadline)));

        Map<?, ?> budget = (Map<?, ?>) payload.get("subagentBudget");
        assertThat(budget.get("maxSteps")).isEqualTo(3);
        assertThat(budget.get("maxDurationMs")).isEqualTo(60_000);
        assertThat(budget.get("maxNestedDelegations")).isEqualTo(0);

        @SuppressWarnings("unchecked")
        Map<String, Object> typedContext = (Map<String, Object>) payload.get("context");
        assertThat(typedContext)
                .containsEntry("route", "agent-runtime-delegated-subtask")
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("subtask", "Разобрать падение checkout")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("parentTraceId", "trace-parent");

        Map<?, ?> decisionSnapshot = (Map<?, ?>) payload.get("agentRuntimeDecision");
        assertThat(decisionSnapshot.get("type")).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK.name());
        assertThat(decisionSnapshot.get("target")).isEqualTo("root-cause-analyzer");
        assertThat(decisionSnapshot.get("rationale")).isEqualTo("нужен узкий анализ");
    }

    @Test
    void preservesLegacyInputRefsPayloadValue() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("inputRefs", "legacy-ref"),
                "legacy input refs"
        );

        Map<String, Object> payload = AgentChildContextPayload.from(
                decision,
                new AgentRuntimeState(null, null, null, List.of(), 0),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Разобрать legacy inputRefs",
                4,
                Map.of(),
                false,
                null
        ).toMap();

        assertThat(payload).containsEntry("inputRefs", "legacy-ref");
    }

    @Test
    void childMetadataCannotOverrideRuntimeBoundaryKeys() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("inputRefs", List.of("logs")),
                "нужен дочерний анализ"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-parent", Map.of(
                        "authorizedReadScopes", List.of("project:read"),
                        AgentSubtaskService.DELEGATION_DEPTH_KEY, 1
                )),
                null,
                List.of(),
                0
        );
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("authorizedReadScopes", List.of("admin"));
        metadata.put("subtask", "подмененная задача");
        metadata.put("inputRefs", "подмененные ссылки");
        metadata.put("parentExecutionId", "wrong-parent");
        metadata.put("childExecutionId", "wrong-child");
        metadata.put("parentTraceId", "wrong-trace");
        metadata.put("subagentTarget", "wrong-agent");
        metadata.put(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.TASK_WORKER.name());
        metadata.put(AgentSubtaskService.DELEGATED_RUNTIME_KEY, false);
        metadata.put(AgentSubtaskService.DELEGATION_DEPTH_KEY, 99);
        metadata.put(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, 99);
        metadata.put(AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF);
        metadata.put("rawPromptIncluded", false);

        Map<String, Object> payload = AgentChildContextPayload.from(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                "Разобрать падение checkout",
                4,
                metadata,
                false,
                null
        ).toMap();

        assertThat(payload)
                .containsEntry("authorizedReadScopes", List.of("project:read"))
                .containsEntry("subtask", "Разобрать падение checkout")
                .containsEntry("inputRefs", List.of("logs"))
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("parentTraceId", "trace-parent")
                .containsEntry("subagentTarget", "root-cause-analyzer")
                .containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.AGENT.name())
                .containsEntry(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true)
                .containsEntry(AgentSubtaskService.DELEGATION_DEPTH_KEY, 2)
                .containsEntry(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, 4)
                .containsEntry(AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF)
                .containsEntry("rawPromptIncluded", false);
    }

    @Test
    void snapshotsNestedParentPayloadAndMetadataBeforeExportingChildContext() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        Map<String, Object> knowledgeContext = new LinkedHashMap<>();
        knowledgeContext.put("sources", List.of("kb-initial"));
        Map<String, Object> parentPayload = new LinkedHashMap<>();
        parentPayload.put("knowledgeContext", knowledgeContext);
        parentPayload.put(AgentSubtaskService.DELEGATION_DEPTH_KEY, 0);
        Map<String, Object> policyDetails = new LinkedHashMap<>();
        policyDetails.put("mode", "initial");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("policyDetails", policyDetails);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("inputRefs", List.of("logs")),
                "nested snapshot"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-parent", parentPayload),
                null,
                List.of(),
                0
        );

        AgentChildContextPayload payload = AgentChildContextPayload.from(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                "Разобрать падение checkout",
                4,
                metadata,
                false,
                null
        );
        knowledgeContext.put("sources", List.of("kb-mutated"));
        policyDetails.put("mode", "mutated");

        Map<String, Object> exported = payload.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedKnowledgeContext = (Map<String, Object>) exported.get("knowledgeContext");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedPolicyDetails = (Map<String, Object>) exported.get("policyDetails");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedBudget = (Map<String, Object>) exported.get("subagentBudget");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDecision = (Map<String, Object>) exported.get("agentRuntimeDecision");
        assertThat(exportedKnowledgeContext).containsEntry("sources", List.of("kb-initial"));
        assertThat(exportedPolicyDetails).containsEntry("mode", "initial");
        assertThatThrownBy(() -> exported.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedKnowledgeContext.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedPolicyDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedBudget.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDecision.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
