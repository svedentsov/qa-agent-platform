package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Выполняет фоновое делегирование дочернему агенту и публикует поздний результат в родительский чат.
 */
final class AgentBackgroundDelegationService {

    private final AgentAsyncDelegationRegistry asyncDelegationRegistry;
    @Nullable
    private final AgentBackgroundChildResultReentryService backgroundChildResultReentryService;
    private final AgentDelegationPolicy delegationPolicy;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final AgentChildRuntimeLauncher childRuntimeLauncher;
    private final AgentChildTrajectoryRecorder childTrajectoryRecorder;
    private final AgentChildContextFactory childContextFactory;
    private final int maxDelegationDepth;

    AgentBackgroundDelegationService(
            AgentAsyncDelegationRegistry asyncDelegationRegistry,
            @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
            AgentDelegationPolicy delegationPolicy,
            AgentDelegationTextSanitizer textSanitizer,
            AgentChildRuntimeLauncher childRuntimeLauncher,
            AgentChildTrajectoryRecorder childTrajectoryRecorder,
            AgentChildContextFactory childContextFactory,
            int maxDelegationDepth
    ) {
        this.asyncDelegationRegistry = asyncDelegationRegistry == null ? new AgentAsyncDelegationRegistry() : asyncDelegationRegistry;
        this.backgroundChildResultReentryService = backgroundChildResultReentryService;
        this.delegationPolicy = delegationPolicy;
        this.textSanitizer = textSanitizer;
        this.childRuntimeLauncher = childRuntimeLauncher;
        this.childTrajectoryRecorder = childTrajectoryRecorder;
        this.childContextFactory = childContextFactory;
        this.maxDelegationDepth = maxDelegationDepth;
    }

    Mono<AgentRuntimeObservation> delegate(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        String target = decision == null ? null : decision.target();
        if (!hasText(target)) {
            return Mono.just(failure(
                    "DELEGATE_TASK",
                    "Нужно указать целевого подагента.",
                    AgentBackgroundDelegationFailureDetails.missingTarget().toMap()
            ));
        }
        return delegationPolicy.denyIfBlocked(decision, state, parentExecutionId, true, false)
                .map(Mono::just)
                .orElseGet(() -> delegateAllowed(decision, state, parentExecutionId, approvalSatisfied, approvalId, target));
    }

    private Mono<AgentRuntimeObservation> delegateAllowed(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            boolean approvalSatisfied,
            @Nullable String approvalId,
            String target
    ) {
        if (AgentRuntimeDelegationDepth.from(state) >= maxDelegationDepth) {
            int currentDepth = AgentRuntimeDelegationDepth.from(state);
            return Mono.just(failure(
                    "DELEGATE_TASK",
                    "Достигнут лимит глубины вложенного делегирования подагентам.",
                    AgentBackgroundDelegationFailureDetails
                            .maxDepth(target, parentExecutionId, currentDepth, maxDelegationDepth)
                            .toMap()
            ));
        }
        UUID childExecutionId = UUID.randomUUID();
        AgentContext childContext = childContextFactory.create(decision, state, parentExecutionId, childExecutionId, approvalSatisfied, approvalId);
        AgentAsyncDelegationRegistry.Registration registration = asyncDelegationRegistry.register(
                parentExecutionId,
                childExecutionId,
                target,
                textSanitizer.sanitizedSubtask(decision, state),
                asyncDelegationMetadata(decision, state, approvalSatisfied, approvalId)
        );
        if (!registration.accepted()) {
            return Mono.just(failure("DELEGATE_TASK", "Фоновое делегирование отклонено: достигнут лимит активных дочерних задач.", backgroundCapacityDetails(
                    target,
                    parentExecutionId,
                    childExecutionId,
                    registration
            )));
        }
        AgentContext backgroundChildContext = withAsyncDelegationHandle(childContext, registration.entry());
        UUID asyncDelegationHandleId = registration.entry().handleId();
        Mono<AgentRuntimeObservation> childRun = Mono.defer(() ->
                childRuntimeLauncher.execute(decision, state, target, parentExecutionId, childExecutionId, backgroundChildContext)
        );
        Mono<Void> backgroundRun = delayIfRequested(childRun, decision)
                .takeUntilOther(asyncDelegationRegistry.cancelSignal(asyncDelegationHandleId))
                .flatMap(observation -> childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                        .then(Mono.fromRunnable(() -> asyncDelegationRegistry.complete(asyncDelegationHandleId, observation)))
                        .then(publishBackgroundResult(decision, state, parentExecutionId, childExecutionId, asyncDelegationHandleId, target, observation)))
                .onErrorResume(error -> {
                    AgentRuntimeObservation observation = failure(
                            "subagent:" + target,
                            errorMessage(error),
                            new AgentBackgroundChildFailureDetails(
                                    target,
                                    parentExecutionId,
                                    childExecutionId,
                                    asyncDelegationHandleId,
                                    error
                            ).toMap()
                    );
                    return childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                            .then(Mono.fromRunnable(() -> asyncDelegationRegistry.fail(asyncDelegationHandleId, observation)))
                            .then(publishBackgroundResult(decision, state, parentExecutionId, childExecutionId, asyncDelegationHandleId, target, observation));
                })
                .doOnError(error -> {
                    // Родительский ход уже получил устойчивый дескриптор; поздняя доставка не должна ломать его.
                })
                .onErrorResume(error -> Mono.empty());
        backgroundRun.subscribeOn(Schedulers.boundedElastic()).subscribe();
        return Mono.just(startedObservation(decision, state, parentExecutionId, childExecutionId, target, registration, approvalSatisfied, approvalId));
    }

    private Mono<AgentRuntimeObservation> delayIfRequested(Mono<AgentRuntimeObservation> run, AgentRuntimeDecision decision) {
        Integer runtimeHoldMs = AgentRuntimeDecisionArgumentsSnapshot.from(decision).integerValue("runtimeHoldMs", null);
        if (runtimeHoldMs == null || runtimeHoldMs <= 0) {
            return run;
        }
        return Mono.delay(Duration.ofMillis(Math.min(runtimeHoldMs, 5_000L))).then(run);
    }

    private AgentRuntimeObservation startedObservation(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            AgentAsyncDelegationRegistry.Registration registration,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        Map<String, Object> details = new AgentBackgroundDelegationStartedTraceDetails(
                state,
                target,
                parentExecutionId,
                childExecutionId,
                registration,
                approvalSatisfied,
                approvalId
        ).toMap();
        String acknowledgement = backgroundAcknowledgement(details);
        return new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.SUCCESS,
                acknowledgement,
                details,
                "tool",
                "DELEGATE_TASK",
                acknowledgement,
                acknowledgement + " Продолжай без ожидания позднего результата."
        );
    }

    private String backgroundAcknowledgement(Map<String, Object> details) {
        String handleId = value(details.get("asyncDelegationHandleId"));
        String handle = handleId.isBlank() ? "" : " Дескриптор: " + handleId + ".";
        return "Фоновая дочерняя задача запущена." + handle + " Статус: выполняется. Результат будет добавлен в этот чат.";
    }

    private AgentBackgroundDelegationMetadataDetails asyncDelegationMetadata(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        return new AgentBackgroundDelegationMetadataDetails(
                AgentRuntimeDelegationDepth.from(state),
                approvalSatisfied,
                textSanitizer.inputRefs(decision).size(),
                textSanitizer.sanitizedSubtask(decision, state).length(),
                sessionId(state),
                approvalId
        );
    }

    private AgentContext withAsyncDelegationHandle(
            AgentContext context,
            AgentAsyncDelegationRegistry.Entry entry
    ) {
        return AgentBackgroundDelegationContextPayload.attachTo(context, entry);
    }

    private Map<String, Object> backgroundCapacityDetails(
            String target,
            UUID parentExecutionId,
            UUID childExecutionId,
            AgentAsyncDelegationRegistry.Registration registration
    ) {
        return new AgentBackgroundDelegationCapacityTraceDetails(
                target,
                parentExecutionId,
                childExecutionId,
                registration
        ).toMap();
    }

    private Mono<Void> publishBackgroundResult(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            UUID asyncDelegationHandleId,
            String target,
            AgentRuntimeObservation observation
    ) {
        if (backgroundChildResultReentryService == null) {
            return Mono.empty();
        }
        return backgroundChildResultReentryService.publish(decision, state, parentExecutionId, childExecutionId, asyncDelegationHandleId, target, observation);
    }

    private UUID sessionId(AgentRuntimeState state) {
        if (state != null && state.context() != null && state.context().sessionId() != null) {
            return state.context().sessionId();
        }
        return state == null || state.request() == null ? null : state.request().sessionId();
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

    private String value(Object source) {
        return source == null ? "" : source.toString();
    }
}
