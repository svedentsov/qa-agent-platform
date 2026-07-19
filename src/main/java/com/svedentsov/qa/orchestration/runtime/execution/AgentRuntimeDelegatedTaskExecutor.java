package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDelegationArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Исполняет возможность {@code DELEGATE_TASK}.
 *
 * <p>Executor инкапсулирует режимы делегирования: обычное синхронное,
 * фоновое с поздним результатом и параллельное fan-out делегирование.</p>
 */
final class AgentRuntimeDelegatedTaskExecutor {

    private final AgentSubtaskService subtaskService;
    private final ApprovalRequiredHandler approvalRequiredHandler;
    private final ApprovalExecutionDecorator approvalExecutionDecorator;

    AgentRuntimeDelegatedTaskExecutor(
            AgentSubtaskService subtaskService,
            ApprovalRequiredHandler approvalRequiredHandler,
            ApprovalExecutionDecorator approvalExecutionDecorator
    ) {
        this.subtaskService = subtaskService;
        this.approvalRequiredHandler = approvalRequiredHandler;
        this.approvalExecutionDecorator = approvalExecutionDecorator;
    }

    Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        return execute(decision, state, taskId, false, null);
    }

    Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            boolean approvalSatisfied,
            String approvalId
    ) {
        if (parallelDelegation(decision, state)) {
            return executeParallelDelegatedTask(decision, state, taskId, approvalSatisfied, approvalId);
        }
        String target = decision.target();
        if (!hasText(target)) {
            return Mono.just(failure("DELEGATE_TASK", "Нужно указать целевого подагента.", AgentRuntimeDelegatedTaskFailureDetails.missingTarget().toMap()));
        }
        AgentCapability capability = AgentRuntimeExecutableCapabilityResolver.agent(state == null ? null : state.catalog(), target);
        if (capability == null || capability.type() == AgentCapabilityType.CUSTOM_AGENT) {
            return Mono.just(failure(target, "Целевой подагент недоступен для делегированного выполнения в среде выполнения.", AgentRuntimeDelegatedTaskFailureDetails.targetUnavailable(target).toMap()));
        }
        boolean safeDryRun = AgentRuntimeDecisionArgumentsSnapshot.from(decision).booleanValue("dryRun");
        if (capability.requiresApproval() && !approvalSatisfied && !safeDryRun) {
            return approvalRequiredHandler.create(capability, decision, state, taskId);
        }
        if (backgroundDelegation(decision, state)) {
            return subtaskService.delegateInBackground(decision, state, taskId, approvalSatisfied, approvalId)
                    .map(observation -> approvalExecutionDecorator.decorate(observation, approvalSatisfied, approvalId, state))
                    .map(observation -> withTerminalDelegationIntent(decision, observation));
        }
        return subtaskService.delegate(decision, state, taskId, approvalSatisfied, approvalId)
                .map(observation -> approvalExecutionDecorator.decorate(observation, approvalSatisfied, approvalId, state))
                .map(observation -> withTerminalDelegationIntent(decision, observation));
    }

    private Mono<AgentRuntimeObservation> executeParallelDelegatedTask(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            boolean approvalSatisfied,
            String approvalId
    ) {
        List<String> targets = AgentParallelDelegationTargets.from(decision).asList();
        if (targets.size() < 2) {
            return Mono.just(failure(
                    "DELEGATE_TASK",
                    "Для параллельного делегирования нужны минимум два целевых подагента.",
                    AgentParallelDelegationFailureDetails.insufficientTargets(targets.size()).toMap()
            ));
        }
        if (targets.size() > 4) {
            return Mono.just(failure(
                    "DELEGATE_TASK",
                    "Превышен лимит целей параллельного делегирования.",
                    AgentParallelDelegationFailureDetails.tooManyTargets(targets.size(), 4).toMap()
            ));
        }
        for (String target : targets) {
            AgentCapability capability = AgentRuntimeExecutableCapabilityResolver.agent(state == null ? null : state.catalog(), target);
            if (capability == null || capability.type() == AgentCapabilityType.CUSTOM_AGENT) {
                return Mono.just(failure(
                        target,
                        "Целевой подагент недоступен для параллельного делегированного выполнения в среде выполнения.",
                        AgentRuntimeDelegatedTaskFailureDetails.parallelTargetUnavailable(target, targets).toMap()
                ));
            }
            boolean safeDryRun = AgentRuntimeDecisionArgumentsSnapshot.from(decision).booleanValue("dryRun");
            if (capability.requiresApproval() && !approvalSatisfied && !safeDryRun) {
                return Mono.just(failure(
                        target,
                        "Параллельное делегирование в этом локальном шлюзе поддерживает только цели без изменений данных и без подтверждения.",
                        AgentRuntimeDelegatedTaskFailureDetails.parallelTargetRequiresApproval(target, targets).toMap()
                ));
            }
        }
        return subtaskService.delegateParallel(decision, state, taskId, approvalSatisfied, approvalId)
                .map(observation -> approvalExecutionDecorator.decorate(observation, approvalSatisfied, approvalId, state))
                .map(observation -> withTerminalDelegationIntent(decision, observation));
    }

    private AgentRuntimeObservation withTerminalDelegationIntent(
            AgentRuntimeDecision decision,
            AgentRuntimeObservation observation
    ) {
        if (observation == null || observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
            return observation;
        }
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        if (!arguments.booleanValue("terminalAnswer") || !arguments.booleanValue("explicitDelegation")) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.put("terminalAnswer", true);
        details.put("terminalAnswerReason", AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                observation.status() == AgentRuntimeObservation.Status.SUCCESS
                        ? arguments.stringValue("terminalAnswerReason")
                        : arguments.stringValue("terminalFailureReason"),
                observation.status() == AgentRuntimeObservation.Status.SUCCESS
                        ? "EXPLICIT_DELEGATION_SUCCESS"
                        : "EXPLICIT_DELEGATION_FAILURE"
        ));
        details.put("explicitDelegation", true);
        if (observation.status() == AgentRuntimeObservation.Status.SUCCESS) {
            details.put("delegatedResultSynthesized", true);
            details.put("synthesisSource", "CHILD_FINAL_ANSWER");
        }
        return new AgentRuntimeObservation(
                observation.capabilityName(),
                observation.status(),
                observation.summary(),
                details,
                observation.messageRole(),
                observation.messageName(),
                observation.messageContent(),
                observation.plannerMessageContent()
        );
    }

    private boolean parallelDelegation(AgentRuntimeDecision decision, AgentRuntimeState state) {
        if (AgentParallelDelegationTargets.from(decision).size() > 1) {
            return true;
        }
        AgentRuntimeDelegationArguments arguments = AgentRuntimeDelegationArguments.from(decision);
        if (arguments.parallelRequested()) {
            return true;
        }
        String query = arguments
                .queryOrSubtask(requestQuery(state))
                .toLowerCase(Locale.ROOT);
        return query.contains("parallel delegate")
                || query.contains("parallel delegation")
                || query.contains("parallel subagent")
                || query.contains("parallel children")
                || query.contains("fan out")
                || query.contains("fan-out");
    }

    private boolean backgroundDelegation(AgentRuntimeDecision decision, AgentRuntimeState state) {
        AgentRuntimeDelegationArguments arguments = AgentRuntimeDelegationArguments.from(decision);
        if (arguments.backgroundRequested()) {
            return true;
        }
        String query = arguments
                .queryOrSubtask(requestQuery(state))
                .toLowerCase(Locale.ROOT);
        return query.contains("background child")
                || query.contains("background result")
                || query.contains("late background")
                || query.contains("late result")
                || query.contains("result reentry")
                || query.contains("result re-entry")
                || query.contains("async delegate")
                || query.contains("async subagent");
    }

    private AgentRuntimeObservation failure(String capabilityName, String summary, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }

    private String requestQuery(AgentRuntimeState state) {
        return state == null || state.request() == null ? null : state.request().query();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Задает локальный контракт Approval Required Handler для контура исполнения возможностей agent runtime.
     */
    @FunctionalInterface
    interface ApprovalRequiredHandler {
        Mono<AgentRuntimeObservation> create(
                AgentCapability capability,
                AgentRuntimeDecision decision,
                AgentRuntimeState state,
                UUID taskId
        );
    }

    /**
     * Задает локальный контракт Approval Execution Decorator для контура исполнения возможностей agent runtime.
     */
    @FunctionalInterface
    interface ApprovalExecutionDecorator {
        AgentRuntimeObservation decorate(
                AgentRuntimeObservation observation,
                boolean approvalSatisfied,
                String approvalId,
                AgentRuntimeState state
        );
    }
}
