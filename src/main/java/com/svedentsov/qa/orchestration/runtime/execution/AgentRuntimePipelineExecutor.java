package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Исполняет возможность {@code CALL_PIPELINE}.
 *
 * <p>Executor отвечает за pipeline-specific правила: выбор доступного
 * конвейера из каталога, запуск через {@link AgentPipelineExecutionService} и
 * безопасное отображение результатов. Общие правила подтверждения агентской среды,
 * checkpoint enrichment и context enrichment остаются в фасаде и передаются
 * сюда как callbacks.</p>
 */
final class AgentRuntimePipelineExecutor {

    private final AgentPipelineExecutionService orchestratorService;
    private final ApprovalRequiredHandler approvalRequiredHandler;
    private final RuntimeContextFactory runtimeContextFactory;
    private final ApprovalExecutionDecorator approvalExecutionDecorator;

    AgentRuntimePipelineExecutor(
            AgentPipelineExecutionService orchestratorService,
            ApprovalRequiredHandler approvalRequiredHandler,
            RuntimeContextFactory runtimeContextFactory,
            ApprovalExecutionDecorator approvalExecutionDecorator
    ) {
        this.orchestratorService = orchestratorService;
        this.approvalRequiredHandler = approvalRequiredHandler;
        this.runtimeContextFactory = runtimeContextFactory;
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
        String target = decision.target();
        if (!hasText(target)) {
            return Mono.just(failure(
                    "CALL_PIPELINE",
                    "Нужно указать целевой конвейер.",
                    AgentRuntimePipelineFailureDetails.missingTarget().toMap()
            ));
        }
        AgentCapability capability = executablePipelineCapability(state == null ? null : state.catalog(), target);
        if (capability == null) {
            return Mono.just(failure(
                    target,
                    "Целевой конвейер недоступен для выполнения в среде выполнения.",
                    AgentRuntimePipelineFailureDetails.unavailableTarget(target).toMap()
            ));
        }
        boolean safeDryRun = AgentRuntimeDecisionArgumentsSnapshot.from(decision).booleanValue("dryRun");
        if (capability.requiresApproval() && !approvalSatisfied && !safeDryRun) {
            return approvalRequiredHandler.create(capability, decision, state, taskId);
        }
        AgentContext context = runtimeContextFactory.create(state == null ? null : state.context(), decision, taskId);
        return orchestratorService.runPipeline(target, context, taskId)
                .map(results -> AgentRuntimeResultRenderer.pipelineObservation(target, results))
                .map(observation -> approvalExecutionDecorator.decorate(observation, approvalSatisfied, approvalId, state))
                .onErrorResume(error -> Mono.just(approvalExecutionDecorator.decorate(
                        failure(target, errorMessage(error), AgentRuntimePipelineFailureDetails.executionError(error).toMap()),
                        approvalSatisfied,
                        approvalId,
                        state
                )));
    }

    private AgentCapability executablePipelineCapability(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || !hasText(target)) {
            return null;
        }
        return catalog.visible().stream()
                .filter(capability -> matchesExecutablePipeline(capability, target))
                .findFirst()
                .or(() -> catalog.deferrable().stream()
                        .filter(capability -> matchesExecutablePipeline(capability, target))
                        .findFirst())
                .orElse(null);
    }

    private boolean matchesExecutablePipeline(AgentCapability capability, String target) {
        return capability != null
                && target.equals(capability.name())
                && capability.type() == AgentCapabilityType.PIPELINE
                && capability.availability().isAvailable();
    }

    private AgentRuntimeObservation failure(String capabilityName, String summary, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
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
     * Задает локальный контракт Runtime Context Factory для контура исполнения возможностей agent runtime.
     */
    @FunctionalInterface
    interface RuntimeContextFactory {
        AgentContext create(AgentContext context, AgentRuntimeDecision decision, UUID taskId);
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
