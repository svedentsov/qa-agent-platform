package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeModePolicyEnforcer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.command.AgentRuntimeDeterministicCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Фасад исполнения решений, выбранных агентским планировщиком.
 *
 * <p>Класс связывает {@link AgentRuntimeDecisionType} с конкретными
 * сервисами-исполнителями: RAG, поиск по сессии, вызовы агентов, делегирование,
 * пайплайны, навыки, предложения изменений и действия, требующие подтверждения. Внутри должны
 * оставаться только маршрутизация, middleware, contract validation,
 * artifact wrapping и redaction. Доменная логика отдельной возможности
 * принадлежит соответствующему {@link RuntimeCapabilityExecutor}.</p>
 */
class AgentRuntimeCapabilityExecutionPipeline {

    private static final Pattern TERMINAL_REASON_CODE_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{0,127}");
    private static final String TERMINAL_CAPABILITY_FAILURE = "TERMINAL_CAPABILITY_FAILURE";

    private final AgentRuntimePipelineExecutor pipelineExecutor;
    private final AgentRuntimeAgentCallExecutor agentCallExecutor;
    private final AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor;
    private final AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor;
    private final AgentRuntimeCapabilityContractValidator capabilityContractValidator;
    private final AgentRuntimeModePolicyEnforcer modePolicyEnforcer;
    private final AgentRuntimeCapabilityDispatcher dispatcher;
    private final List<AgentRuntimeMiddleware> middlewares;
    private final AgentRuntimeCapabilityMiddlewareChain middlewareChain;
    private final AgentRuntimeObservationArtifactService observationArtifactService;
    private final AgentRuntimeExecutionContextFactory contextFactory;
    private final AgentRuntimeAuthorizationGuard authorizationGuard;
    private final OrchestrationTelemetry telemetry;

    AgentRuntimeCapabilityExecutionPipeline(AgentRuntimeCapabilityExecutionDependencies dependencies) {
        this.dispatcher = dependencies.dispatcher();
        this.capabilityContractValidator = dependencies.contractValidator();
        this.modePolicyEnforcer = dependencies.modePolicyEnforcer();
        this.middlewareChain = dependencies.middlewareChain();
        this.observationArtifactService = dependencies.observationArtifactService();
        this.contextFactory = dependencies.contextFactory();
        this.authorizationGuard = dependencies.authorizationGuard();
        this.agentCallExecutor = dependencies.agentCallExecutor();
        this.delegatedTaskExecutor = dependencies.delegatedTaskExecutor();
        this.pipelineExecutor = dependencies.pipelineExecutor();
        this.deterministicCommandExecutor = dependencies.deterministicCommandExecutor();
        this.middlewares = dependencies.middlewares();
        this.telemetry = dependencies.telemetry();
    }

    /**
     * Выполняет обычное runtime-решение и возвращает наблюдение для следующего
     * шага планировщика.
     *
     * <p>Все результаты проходят через middleware и post-processing, включая
     * метаданные инструментов провайдера, очистку и вывод через артефакты для больших
     * ответов. Действия с побочными эффектами должны либо требовать approval,
     * либо явно возвращать контролируемое наблюдение об отказе.</p>
     */
    public Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.CAPABILITY_EXECUTE,
                correlation(state, taskId),
                executeInternal(decision, state, taskId)
        );
    }

    private Mono<AgentRuntimeObservation> executeInternal(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        if (decision == null) {
            return Mono.just(failure(
                    "runtime",
                    "Решение агентского режима отсутствует.",
                    AgentCapabilityExecutionFailureDetails.empty().toMap()
            ));
        }
        Optional<AgentRuntimeObservation> modeFailure = modePolicyEnforcer.validate(decision, state);
        if (modeFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(modeFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
        }
        Optional<AgentRuntimeObservation> contractFailure = capabilityContractValidator.validate(decision, state);
        if (contractFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(contractFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
        }
        Mono<AgentRuntimeObservation> execution = executeDecision(decision, state, taskId);
        return executeThroughMiddleware(decision, state, taskId, () -> execution.map(observation -> providerToolObservation(observation, decision)));
    }

    private Mono<AgentRuntimeObservation> executeDecision(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        Optional<Mono<AgentRuntimeObservation>> execution = dispatcher.dispatch(decision, state, taskId);
        if (execution.isEmpty()) {
            return Mono.just(failure(
                    decision.type().name(),
                    "Для типа решения агентского режима не настроен исполнитель.",
                    AgentCapabilityExecutionFailureDetails.unsupportedDecision(decision.type()).toMap()
            ));
        }
        return execution.get();
    }

    /**
     * Возобновляет исполнение решения после подтверждения пользователя.
     *
     * <p>Метод разрешен только для вызовов возможностей с потенциальным побочным
     * эффектом. Он обязан сохранить происхождение подтверждения и контрольную точку побочного эффекта
     * в наблюдении, чтобы UI и trajectory могли доказать, что действие было
     * выполнено после подтверждения, а не до него.</p>
     */
    public Mono<AgentRuntimeObservation> executeApproved(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalId
    ) {
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.APPROVAL,
                correlation(state, taskId),
                executeApprovedInternal(decision, state, taskId, approvalId)
        );
    }

    private Mono<AgentRuntimeObservation> executeApprovedInternal(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalId
    ) {
        if (decision == null) {
            return Mono.just(failure(
                    "runtime",
                    "Подтвержденное решение агентского режима отсутствует.",
                    AgentCapabilityExecutionFailureDetails.approvedDecisionMissing(approvalId).toMap()
            ));
        }
        Optional<AgentRuntimeObservation> preflightFailure = preflightApproved(decision, state);
        if (preflightFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(preflightFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
        }
        Mono<AgentRuntimeObservation> execution = switch (decision.type()) {
            case CALL_AGENT -> agentCallExecutor.execute(decision, state, taskId, true, approvalId);
            case DELEGATE_TASK -> executeApprovedDelegation(decision, state, taskId, approvalId);
            case CALL_PIPELINE -> pipelineExecutor.execute(decision, state, taskId, true, approvalId);
            case DETERMINISTIC_COMMAND -> deterministicCommandExecutor.executeApproved(decision, state, taskId, approvalId);
            default -> Mono.just(failure(
                    decision.type().name(),
                    "Возобновление после подтверждения поддерживает только вызовы возможностей с побочным эффектом.",
                    AgentCapabilityExecutionFailureDetails.approvedUnsupported(approvalId, decision.type()).toMap()
            ));
        };
        return executeThroughMiddleware(decision, state, taskId, () -> execution.map(observation -> providerToolObservation(observation, decision)));
    }

    private String correlation(AgentRuntimeState state, UUID taskId) {
        if (state != null && state.context() != null) {
            String traceId = state.context().traceId();
            if (traceId != null && !traceId.isBlank()) return traceId;
            if (state.context().sessionId() != null) return state.context().sessionId().toString();
        }
        return taskId == null ? null : taskId.toString();
    }

    private Mono<AgentRuntimeObservation> executeApprovedDelegation(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalId
    ) {
        String target = decision.target() == null ? "" : decision.target();
        AgentCapability checkpoint = AgentRuntimeExecutableCapabilityResolver.agent(
                state == null ? null : state.catalog(),
                target
        );
        if (checkpoint == null) {
            return Mono.just(failure(
                    target,
                    "Approved delegation checkpoint is unavailable.",
                    Map.of("failureCode", "APPROVED_CAPABILITY_CHECKPOINT_MISSING", "target", target)
            ));
        }
        AgentContext context;
        try {
            context = contextFactory.create(state == null ? null : state.context(), decision, taskId);
        } catch (RuntimeException error) {
            return Mono.just(failure(
                    target,
                    AgentRuntimeLogSanitizer.errorSummary(error),
                    Map.of("failureCode", "APPROVED_AUTHORIZATION_CONTEXT_INVALID", "target", target)
            ));
        }
        Optional<String> denied = agentAuthorizationDenyReason(
                target,
                context,
                checkpoint,
                true
        );
        if (denied.isPresent()) {
            return Mono.just(failure(
                    target,
                    denied.get(),
                    Map.of("failureCode", "AGENT_AUTHORIZATION_DENIED", "target", target)
            ));
        }
        return delegatedTaskExecutor.execute(decision, state, taskId, true, approvalId);
    }

    private Optional<String> agentAuthorizationDenyReason(
            String agentName,
            AgentContext context,
            AgentCapability checkpoint,
            boolean approvalSatisfied
    ) {
        return approvalSatisfied
                ? authorizationGuard.denyAgent(agentName, context, checkpoint)
                : authorizationGuard.denyAgent(agentName, context);
    }

    public Optional<AgentRuntimeObservation> preflightApproved(
            AgentRuntimeDecision decision,
            AgentRuntimeState state
    ) {
        Optional<AgentRuntimeObservation> modeFailure = modePolicyEnforcer.validateApproved(decision, state);
        if (modeFailure.isPresent()) {
            return modeFailure;
        }
        return capabilityContractValidator.validate(decision, state);
    }

    private Mono<AgentRuntimeObservation> executeThroughMiddleware(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            AgentRuntimeMiddleware.RuntimeCapabilityExecution execution
    ) {
        return middlewareChain.execute(
                decision,
                state,
                taskId,
                execution,
                this::withMiddlewareTrace,
                observation -> observationArtifactService.withArtifactBackedOutput(observation, state),
                observation -> withTerminalFailureIntent(decision, observation)
        );
    }

    /**
     * Preserves the caller-owned terminal intent when execution stops before a capability can produce
     * its normal result (for example, at mode or input-contract validation).
     *
     * <p>The conversation loop consumes terminal intent from observations, not decisions. Without this
     * boundary invariant an explicit, terminal command that fails validation is accidentally handed back
     * to the model planner. Only failure-like observations are decorated, so ordinary planner decisions and
     * pending approvals retain their existing retry/resume semantics.</p>
     */
    private AgentRuntimeObservation withTerminalFailureIntent(
            AgentRuntimeDecision decision,
            AgentRuntimeObservation observation
    ) {
        if (observation == null
                || (observation.status() != AgentRuntimeObservation.Status.FAILURE
                && observation.status() != AgentRuntimeObservation.Status.UNSUPPORTED)) {
            return observation;
        }
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        if (!arguments.booleanValue("terminalAnswer")) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.put("terminalAnswer", true);
        details.put("terminalAnswerReason", terminalFailureReason(arguments, observation));
        if (arguments.booleanValue("explicitAgentCall")) {
            details.put("explicitAgentCall", true);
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

    private String terminalFailureReason(
            AgentRuntimeDecisionArgumentsSnapshot arguments,
            AgentRuntimeObservation observation
    ) {
        String requestedFailureReason = safeTerminalFailureReason(arguments.stringValue("terminalFailureReason"));
        if (requestedFailureReason != null) {
            return requestedFailureReason;
        }
        Object observationReason = observation.details() == null
                ? null
                : observation.details().get("terminalAnswerReason");
        String preservedObservationReason = safeTerminalFailureReason(observationReason);
        return preservedObservationReason == null ? TERMINAL_CAPABILITY_FAILURE : preservedObservationReason;
    }

    private String safeTerminalFailureReason(Object value) {
        String reason = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (reason == null) {
            return null;
        }
        String normalized = reason.trim();
        if (!TERMINAL_REASON_CODE_PATTERN.matcher(normalized).matches()
                || normalized.contains("SUCCESS")
                || normalized.contains("COMPLETED")) {
            return null;
        }
        return normalized;
    }

    private AgentRuntimeObservation withMiddlewareTrace(AgentRuntimeObservation observation) {
        if (middlewares.isEmpty() || observation == null) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.put("middlewareTrace", AgentRuntimeMiddlewareTraceDetails.from(middlewares).toMap());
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

    private AgentRuntimeObservation providerToolObservation(
            AgentRuntimeObservation observation,
            AgentRuntimeDecision decision
    ) {
        if (observation == null || decision == null) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.putAll(AgentRuntimeProviderToolCallMetadata.from(decision).toMap());
        if (details.equals(observation.details())) {
            return observation;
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

    private AgentRuntimeObservation failure(String capabilityName, String summary, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }
}
