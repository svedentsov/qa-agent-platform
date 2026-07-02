package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestMessage;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestRequest;
import com.svedentsov.qa.agent.builder.api.dto.CustomAgentTestResponse;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Исполняет возможность {@code CALL_AGENT}.
 *
 * <p>Executor отделяет прямой вызов системных, инструментальных и пользовательских
 * агентов от общего фасада. Общие правила подтверждения и обогащения контекста агентской среды
 * остаются в {@link CapabilityExecutionEngine} и передаются сюда callbacks.</p>
 */
final class AgentRuntimeAgentCallExecutor {

    private final AgentOrchestratorService orchestratorService;
    private final CustomAgentRuntimeService customAgentRuntimeService;
    private final ApprovalRequiredHandler approvalRequiredHandler;
    private final RuntimeContextFactory runtimeContextFactory;
    private final ApprovalExecutionDecorator approvalExecutionDecorator;

    AgentRuntimeAgentCallExecutor(
            AgentOrchestratorService orchestratorService,
            CustomAgentRuntimeService customAgentRuntimeService,
            ApprovalRequiredHandler approvalRequiredHandler,
            RuntimeContextFactory runtimeContextFactory,
            ApprovalExecutionDecorator approvalExecutionDecorator
    ) {
        this.orchestratorService = orchestratorService;
        this.customAgentRuntimeService = customAgentRuntimeService;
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
                    "CALL_AGENT",
                    "Нужно указать целевого агента.",
                    AgentRuntimeAgentCallFailureDetails.missingTarget().toMap()
            ));
        }
        AgentCapability capability = AgentRuntimeExecutableCapabilityResolver.agent(state == null ? null : state.catalog(), target);
        if (capability == null) {
            return Mono.just(failure(
                    target,
                    "Целевой агент недоступен для выполнения в среде выполнения.",
                    AgentRuntimeAgentCallFailureDetails.targetUnavailable(target).toMap()
            ));
        }
        boolean effectiveApprovalSatisfied = approvalSatisfied || delegatedApprovalSatisfied(state, target);
        String effectiveApprovalId = hasText(approvalId) ? approvalId : delegatedApprovalId(state);
        if (capability.requiresApproval() && !effectiveApprovalSatisfied) {
            return approvalRequiredHandler.create(capability, decision, state, taskId);
        }
        if (capability.type() == AgentCapabilityType.CUSTOM_AGENT) {
            return executeCustomAgent(decision, state, target)
                    .map(observation -> approvalExecutionDecorator.decorate(
                            observation,
                            effectiveApprovalSatisfied,
                            effectiveApprovalId,
                            state
                    ));
        }
        AgentContext context = runtimeContextFactory.create(state == null ? null : state.context(), decision, taskId);
        return orchestratorService.invokeSingle(target, context)
                .map(this::fromAgentResult)
                .map(observation -> approvalExecutionDecorator.decorate(
                        observation,
                        effectiveApprovalSatisfied,
                        effectiveApprovalId,
                        state
                ))
                .onErrorResume(error -> Mono.just(approvalExecutionDecorator.decorate(
                        failure(target, errorMessage(error), AgentRuntimeAgentCallFailureDetails.executionError(error).toMap()),
                        effectiveApprovalSatisfied,
                        effectiveApprovalId,
                        state
                )));
    }

    private boolean delegatedApprovalSatisfied(AgentRuntimeState state, String target) {
        if (!hasText(target) || state == null || state.context() == null || state.context().payload() == null) {
            return false;
        }
        Map<String, Object> payload = state.context().payload();
        Object satisfied = payload.get(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY);
        String approvedTarget = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                payload.get(AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY)
        );
        return AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf(satisfied)
                && target.equals(approvedTarget);
    }

    private String delegatedApprovalId(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                state.context().payload().get(AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY)
        );
    }

    private Mono<AgentRuntimeObservation> executeCustomAgent(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            String target
    ) {
        AgentInvocationDto mention = customAgentMention(state, target);
        if (mention == null) {
            return Mono.just(failure(
                    target,
                    "В состоянии среды выполнения отсутствует упоминание пользовательского агента.",
                    AgentRuntimeAgentCallFailureDetails.targetUnavailable(target).toMap()
            ));
        }
        CustomAgentTestRequest request = customAgentRequest(mention, state, decision);
        return customAgentRuntimeService.test(request)
                .map(response -> fromCustomAgentResponse(mention, response))
                .onErrorResume(error -> Mono.just(failure(
                        target,
                        errorMessage(error),
                        AgentRuntimeAgentCallFailureDetails.customAgentExecutionError(error, mention.id()).toMap()
                )));
    }

    private AgentRuntimeObservation fromAgentResult(AgentResult result) {
        if (result == null) {
            return failure(
                    "CALL_AGENT",
                    "Выполнение агента не вернуло результат.",
                    AgentRuntimeAgentCallFailureDetails.empty().toMap()
            );
        }
        AgentRuntimeObservation.Status status = result.status() == AgentResult.Status.SUCCESS
                ? AgentRuntimeObservation.Status.SUCCESS
                : AgentRuntimeObservation.Status.FAILURE;
        return new AgentRuntimeObservation(
                result.agentName(),
                status,
                AgentRuntimeResultRenderer.summaryOrStatus(result),
                AgentRuntimeAgentResultDetails.from(result).toMap()
        );
    }

    private AgentRuntimeObservation fromCustomAgentResponse(AgentInvocationDto mention, CustomAgentTestResponse response) {
        if (response == null) {
            return failure(
                    customAgentCapabilityName(mention),
                    "Выполнение пользовательского агента не вернуло результат.",
                    AgentRuntimeAgentCallFailureDetails.empty().toMap()
            );
        }
        return new AgentRuntimeObservation(
                customAgentCapabilityName(mention),
                AgentRuntimeObservation.Status.SUCCESS,
                hasText(response.answer()) ? response.answer() : "Пользовательский агент завершился без текстового ответа.",
                AgentRuntimeCustomAgentResponseDetails.from(mention, response).toMap()
        );
    }

    private CustomAgentTestRequest customAgentRequest(
            AgentInvocationDto mention,
            AgentRuntimeState state,
            AgentRuntimeDecision decision
    ) {
        return new CustomAgentTestRequest(
                mention.id(),
                mention.name(),
                mention.description(),
                mention.prompt(),
                null,
                customAgentTask(state, decision),
                customAgentHistory(state),
                mention.skills(),
                mention.skillIds(),
                customAgentModelName(mention, state)
        );
    }

    private String customAgentTask(AgentRuntimeState state, AgentRuntimeDecision decision) {
        return AgentRuntimeTaskTextArguments.from(decision)
                .taskOrQuery(requestQuery(state), "Продолжи текущую QA-задачу.");
    }

    private List<CustomAgentTestMessage> customAgentHistory(AgentRuntimeState state) {
        if (state == null || state.request() == null || state.request().history() == null) {
            return List.of();
        }
        return state.request().history().stream()
                .filter(message -> message != null && hasText(message.content()))
                .map(this::customAgentMessage)
                .toList();
    }

    private CustomAgentTestMessage customAgentMessage(MessageDto message) {
        return new CustomAgentTestMessage(message.type(), message.content());
    }

    private AgentInvocationDto customAgentMention(AgentRuntimeState state, String target) {
        if (state == null || state.request() == null || state.request().agentMentions() == null) {
            return null;
        }
        return state.request().agentMentions().stream()
                .filter(mention -> mention != null && mention.isCustomAgent())
                .filter(mention -> target.equals(customAgentCapabilityName(mention))
                        || target.equals(mention.id())
                        || target.equals(mention.name()))
                .findFirst()
                .orElse(null);
    }

    private String customAgentCapabilityName(AgentInvocationDto mention) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(mention.id(), mention.name(), "custom-agent");
    }

    private String customAgentModelName(AgentInvocationDto mention, AgentRuntimeState state) {
        String modelName = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                mention.modelName(),
                state == null || state.request() == null ? null : state.request().modelName()
        );
        return modelName == null ? "" : modelName;
    }

    private String requestQuery(AgentRuntimeState state) {
        return state == null || state.request() == null ? null : state.request().query();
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

    @FunctionalInterface
    interface ApprovalRequiredHandler {
        Mono<AgentRuntimeObservation> create(
                AgentCapability capability,
                AgentRuntimeDecision decision,
                AgentRuntimeState state,
                UUID taskId
        );
    }

    @FunctionalInterface
    interface RuntimeContextFactory {
        AgentContext create(AgentContext context, AgentRuntimeDecision decision, UUID taskId);
    }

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
