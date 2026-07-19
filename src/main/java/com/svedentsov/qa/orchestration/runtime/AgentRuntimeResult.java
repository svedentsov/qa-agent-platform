package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.svedentsov.qa.orchestration.runtime.state.RuntimeMachineState;
import com.svedentsov.qa.orchestration.runtime.state.RuntimeStateMachine;
import com.svedentsov.qa.orchestration.runtime.state.RuntimeTerminalOutcome;
import com.svedentsov.qa.orchestration.runtime.state.RuntimeTransition;

/**
 * Итог одного запуска агентской среды.
 *
 * <p>Содержит финальный ответ, признак завершенности, список наблюдений и только
 * дополняемой трассы. Этот объект сохраняется и отображается в UI, поэтому все
 * элементы трассы должны оставаться отредактированными и понятными пользователю.</p>
 */
public record AgentRuntimeResult(
    String finalAnswer,
    boolean incomplete,
    List<AgentRuntimeObservation> observations,
    List<Map<String, Object>> trace,
    AgentRuntimeStatus status,
    List<UUID> usedEvidenceIds
) {

    public AgentRuntimeResult {
        finalAnswer = finalAnswer == null ? "" : finalAnswer.trim();
        status = normalizedStatus(status, incomplete, finalAnswer);
        validateLifecycleProjection(status);
        incomplete = incomplete || !status.successful();
        observations = List.copyOf(observations == null ? List.of() : observations);
        trace = traceSnapshot(trace);
        usedEvidenceIds = evidenceIdsSnapshot(usedEvidenceIds);
    }

    public static AgentRuntimeResult controlledAnswer(String finalAnswer, List<Map<String, Object>> trace) {
        return new AgentRuntimeResult(
            finalAnswer,
            true,
            List.of(),
            trace,
            AgentRuntimeStatus.CONTROLLED_STOP,
            java.util.List.of()
        );
    }

    public static AgentRuntimeResult budgetExhaustedAnswer(String finalAnswer, List<Map<String, Object>> trace) {
        return new AgentRuntimeResult(
            finalAnswer,
            true,
            List.of(),
            trace,
            AgentRuntimeStatus.BUDGET_EXHAUSTED,
            java.util.List.of()
        );
    }

    public static AgentRuntimeResult incompleteAnswer(
        String finalAnswer,
        List<AgentRuntimeObservation> observations,
        List<Map<String, Object>> trace
    ) {
        return new AgentRuntimeResult(
            finalAnswer,
            true,
            observations,
            trace,
            AgentRuntimeStatus.INCOMPLETE,
            java.util.List.of()
        );
    }

    public boolean completed() {
        return status.successful();
    }

    private static AgentRuntimeStatus normalizedStatus(
        AgentRuntimeStatus status,
        boolean incomplete,
        String finalAnswer
    ) {
        if (status != null) {
            if (status == AgentRuntimeStatus.COMPLETED && (incomplete || !hasText(finalAnswer))) {
                return AgentRuntimeStatus.INCOMPLETE;
            }
            return status;
        }
        if (incomplete || !hasText(finalAnswer)) {
            return AgentRuntimeStatus.INCOMPLETE;
        }
        return AgentRuntimeStatus.COMPLETED;
    }

    private static List<Map<String, Object>> traceSnapshot(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
            .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
            .toList();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static List<UUID> evidenceIdsSnapshot(List<UUID> evidenceIds) {
        List<UUID> ids = List.copyOf(evidenceIds == null ? List.of() : evidenceIds);
        if (new java.util.LinkedHashSet<>(ids).size() != ids.size()) {
            throw new IllegalArgumentException("usedEvidenceIds must not contain duplicates");
        }
        return ids;
    }

    private static void validateLifecycleProjection(AgentRuntimeStatus status) {
        RuntimeMachineState state = RuntimeStateMachine.apply(
                RuntimeMachineState.initial(), new RuntimeTransition.StartPlanning());
        if (status == AgentRuntimeStatus.PENDING_APPROVAL) {
            state = RuntimeStateMachine.apply(state, new RuntimeTransition.BeginExecution());
            state = RuntimeStateMachine.apply(state, new RuntimeTransition.AwaitApproval());
        } else {
            RuntimeTerminalOutcome outcome = switch (status) {
                case COMPLETED -> RuntimeTerminalOutcome.SUCCEEDED;
                case CONTROLLED_STOP -> RuntimeTerminalOutcome.CONTROLLED_STOP;
                case PROVIDER_ERROR -> RuntimeTerminalOutcome.PROVIDER_ERROR;
                case BUDGET_EXHAUSTED -> RuntimeTerminalOutcome.BUDGET_EXHAUSTED;
                case TIMEOUT -> RuntimeTerminalOutcome.TIMED_OUT;
                case CANCELLED -> RuntimeTerminalOutcome.CANCELLED;
                case INCOMPLETE -> RuntimeTerminalOutcome.INCOMPLETE;
                case FAILED -> RuntimeTerminalOutcome.FAILED;
                case PENDING_APPROVAL -> throw new IllegalStateException("pending approval is not terminal");
            };
            state = RuntimeStateMachine.apply(state, new RuntimeTransition.Finish(outcome));
        }
        if (state.terminal() != status.terminal()) {
            throw new IllegalStateException("runtime lifecycle projection disagrees with status " + status);
        }
    }
}
