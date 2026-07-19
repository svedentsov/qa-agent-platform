package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDelegationArguments;
import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированный сборщик полезной нагрузки для дочернего агентского контекста.
 *
 * <p>Этот контракт удерживает список наследуемых ключей, служебные признаки
 * делегирования, снимок исходного решения и бюджет дочерней агентской среды в одном
 * месте. Наружу по-прежнему возвращается {@code Map}, потому что полезная нагрузка является
 * JSON-подобной границей для {@link AgentContext}.</p>
 */
final record AgentChildContextPayload(
    Map<String, Object> parentPayload,
    String parentTraceId,
    String sanitizedSubtask,
    Object inputRefs,
    String parentExecutionId,
    String childExecutionId,
    String subagentTarget,
    int delegationDepth,
    int maxDelegationDepth,
    Map<String, Object> childDelegationMetadata,
    boolean approvalSatisfied,
    @Nullable String approvalId,
    AgentChildRuntimeDecisionSnapshot decisionSnapshot
) {

    private static final List<String> PRESERVED_CONTEXT_KEYS = List.of(
        AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY,
        "mode",
        AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY,
        AgentTurnContextBuilder.RUNTIME_MODE_FINGERPRINT_KEY,
        "requestIdentity",
        "authorizedReadScopes",
        "authorizedWriteScopes",
        "authorizedProjectIds",
        "authorizedTenantIds",
        "knowledgeContext",
        AgentRuntimeDeadline.CONTEXT_KEY,
        AgentRuntimeCorrelationIds.CONTEXT_KEY
    );

    AgentChildContextPayload {
        parentPayload = AgentRuntimeImmutableMaps.copyNestedNullableValues(parentPayload);
        childDelegationMetadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(childDelegationMetadata);
        parentExecutionId = parentExecutionId == null ? "" : parentExecutionId;
        childExecutionId = childExecutionId == null ? "" : childExecutionId;
        delegationDepth = Math.max(0, delegationDepth);
        maxDelegationDepth = Math.max(0, maxDelegationDepth);
    }

    static AgentChildContextPayload from(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        UUID childExecutionId,
        String sanitizedSubtask,
        int maxDelegationDepth,
        Map<String, Object> childDelegationMetadata,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        return from(
            decision,
            state,
            parentExecutionId,
            null,
            childExecutionId,
            sanitizedSubtask,
            maxDelegationDepth,
            childDelegationMetadata,
            approvalSatisfied,
            approvalId
        );
    }

    static AgentChildContextPayload from(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        @Nullable UUID childRunId,
        UUID childExecutionId,
        String sanitizedSubtask,
        int maxDelegationDepth,
        Map<String, Object> childDelegationMetadata,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        Map<String, Object> payload = parentPayloadForChildExecution(
            state, childRunId, childExecutionId);
        return new AgentChildContextPayload(
            payload,
            parentTraceId(state),
            sanitizedSubtask,
            inputRefs(decision),
            id(parentExecutionId),
            id(childExecutionId),
            decision.target(),
            AgentRuntimeDelegationDepth.fromPayload(payload) + 1,
            maxDelegationDepth,
            childDelegationMetadata,
            approvalSatisfied,
            approvalId,
            AgentChildRuntimeDecisionSnapshot.from(decision)
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>(childDelegationMetadata);
        WorkflowSecurityContext.withoutReserved(
            decisionSnapshot.argumentSnapshot().values()
        ).forEach(payload::putIfAbsent);
        // Метаданные политики применяются первыми; нижележащие ключи границы агентской среды являются инвариантами.
        for (String key : PRESERVED_CONTEXT_KEYS) {
            if (parentPayload.containsKey(key)) {
                payload.put(key, parentPayload.get(key));
            }
        }
        payload.put("subtask", sanitizedSubtask);
        AgentRuntimeDecision childPayloadDecision = AgentRuntimeDecision.delegateTask(
            subagentTarget,
            Map.of(AgentRuntimeContextKeys.SUBTASK, sanitizedSubtask),
            "Делегированная дочерняя задача"
        );
        payload.put(AgentRuntimeContextKeys.QUESTION, sanitizedSubtask);
        payload.put(
            AgentRuntimeContextKeys.CONTEXT,
            AgentRuntimeRequestPayloadDefaults.contextPayload(
                payload,
                childPayloadDecision,
                childContextMetadata()
            )
        );
        payload.put("inputRefs", inputRefs);
        payload.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId);
        payload.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, childExecutionId);
        payload.put(AgentRuntimeContextKeys.PARENT_TRACE_ID, parentTraceId);
        payload.put("subagentTarget", subagentTarget);
        payload.put(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.AGENT.name());
        payload.put(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true);
        payload.put(AgentSubtaskService.DELEGATION_DEPTH_KEY, delegationDepth);
        payload.put(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, maxDelegationDepth);
        putApprovalMetadata(payload);
        payload.put("subagentBudget", new AgentChildRuntimeBudget(3, 60_000, 0).toMap());
        payload.put("agentRuntimeDecision", decisionSnapshot.toMap());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    private Map<String, Object> childContextMetadata() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId);
        context.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, childExecutionId);
        if (hasText(parentTraceId)) {
            context.put(AgentRuntimeContextKeys.PARENT_TRACE_ID, parentTraceId);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(context);
    }

    private void putApprovalMetadata(Map<String, Object> payload) {
        if (!approvalSatisfied) {
            return;
        }
        payload.put(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true);
        payload.put(AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY, subagentTarget);
        if (hasText(approvalId)) {
            payload.put(AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, approvalId);
        }
    }

    private static Map<String, Object> parentPayload(AgentRuntimeState state) {
        return state == null || state.context() == null || state.context().payload() == null
            ? Map.of()
            : state.context().payload();
    }

    private static Map<String, Object> parentPayloadForChildExecution(
        AgentRuntimeState state,
        @Nullable UUID childRunId,
        UUID childExecutionId
    ) {
        Map<String, Object> parent = parentPayload(state);
        AgentRuntimeCorrelationIds correlationIds = state == null
            ? null
            : AgentRuntimeCorrelationIds.from(state.context());
        if (correlationIds == null) {
            return parent;
        }
        Map<String, Object> payload = new LinkedHashMap<>(parent);
        UUID effectiveRunId = childRunId == null ? correlationIds.runId() : childRunId;
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY,
            AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                    new AgentRuntimeCorrelationIds.SessionId(correlationIds.sessionId()),
                    new AgentRuntimeCorrelationIds.BranchId(correlationIds.branchId()),
                    new AgentRuntimeCorrelationIds.TurnId(correlationIds.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(correlationIds.taskId()),
                new AgentRuntimeCorrelationIds.RunId(effectiveRunId),
                childExecutionId == null
                    ? null : new AgentRuntimeCorrelationIds.ExecutionId(childExecutionId),
                correlationIds.workspaceId() == null
                    ? null : new AgentRuntimeCorrelationIds.WorkspaceId(correlationIds.workspaceId())
            ));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    private static String parentTraceId(AgentRuntimeState state) {
        return state == null || state.context() == null ? null : state.context().traceId();
    }

    private static Object inputRefs(AgentRuntimeDecision decision) {
        return AgentRuntimeDelegationArguments.from(decision).inputRefsPayload();
    }

    private static String id(UUID value) {
        return value == null ? "" : value.toString();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Хранит компактный набор данных Agent Child Runtime Budget, передаваемый внутри контура agent runtime.
     */
    private record AgentChildRuntimeBudget(
        int maxSteps,
        int maxDurationMs,
        int maxNestedDelegations
    ) {

        Map<String, Object> toMap() {
            Map<String, Object> budget = new LinkedHashMap<>();
            budget.put("maxSteps", maxSteps);
            budget.put("maxDurationMs", maxDurationMs);
            budget.put("maxNestedDelegations", maxNestedDelegations);
            return budget;
        }
    }

    /**
     * Хранит компактный набор данных Agent Child Runtime Decision Snapshot, передаваемый внутри контура agent runtime.
     */
    private record AgentChildRuntimeDecisionSnapshot(
        String type,
        String target,
        String rationale,
        AgentRuntimeDecisionArgumentsSnapshot argumentSnapshot
    ) {

        AgentChildRuntimeDecisionSnapshot {
            argumentSnapshot = argumentSnapshot == null
                ? new AgentRuntimeDecisionArgumentsSnapshot(Map.of())
                : argumentSnapshot;
        }

        static AgentChildRuntimeDecisionSnapshot from(AgentRuntimeDecision decision) {
            return new AgentChildRuntimeDecisionSnapshot(
                decision.type().name(),
                decision.target(),
                decision.rationale() == null ? "" : decision.rationale(),
                AgentRuntimeDecisionArgumentsSnapshot.from(decision)
            );
        }

        Map<String, Object> toMap() {
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("type", type);
            snapshot.put("target", target);
            snapshot.put("rationale", rationale);
            return snapshot;
        }
    }
}
