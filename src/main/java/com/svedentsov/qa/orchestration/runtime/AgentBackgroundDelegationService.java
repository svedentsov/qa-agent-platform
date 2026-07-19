package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationCommand;
import com.svedentsov.qa.orchestration.runtime.delegation.AgentDurableDelegationInvocationMapper;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationKind;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationProperties;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationStore;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationIdempotencyConflictException;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.ContextView;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Выполняет фоновое делегирование дочернему агенту и публикует поздний результат в родительский чат.
 */
final class AgentBackgroundDelegationService {

    private final AgentAsyncDelegationRegistry asyncDelegationRegistry;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    @Nullable
    private final AgentBackgroundChildResultReentryService backgroundChildResultReentryService;
    private final AgentDelegationPolicy delegationPolicy;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final AgentChildRuntimeLauncher childRuntimeLauncher;
    private final AgentChildTrajectoryRecorder childTrajectoryRecorder;
    private final AgentChildContextFactory childContextFactory;
    private final OrchestrationIdSource idSource;
    private final int maxDelegationDepth;
    @Nullable
    private final AgentContextPacketService contextPacketService;
    @Nullable
    private final DurableDelegationStore durableStore;
    @Nullable
    private final AgentDurableDelegationInvocationMapper durableInvocationMapper;
    @Nullable
    private final DurableDelegationProperties durableProperties;
    @Nullable
    private BackgroundAuthorizationService backgroundAuthorizationService;

    AgentBackgroundDelegationService(
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentDelegationPolicy delegationPolicy,
        AgentDelegationTextSanitizer textSanitizer,
        AgentChildRuntimeLauncher childRuntimeLauncher,
        AgentChildTrajectoryRecorder childTrajectoryRecorder,
        AgentChildContextFactory childContextFactory,
        int maxDelegationDepth,
        @Nullable AgentContextPacketService contextPacketService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationIdSource idSource
    ) {
        this(
            asyncDelegationRegistry,
            backgroundChildResultReentryService,
            delegationPolicy,
            textSanitizer,
            childRuntimeLauncher,
            childTrajectoryRecorder,
            childContextFactory,
            maxDelegationDepth,
            contextPacketService,
            backgroundSupervisor,
            idSource,
            null,
            null,
            null
        );
    }

    AgentBackgroundDelegationService(
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentDelegationPolicy delegationPolicy,
        AgentDelegationTextSanitizer textSanitizer,
        AgentChildRuntimeLauncher childRuntimeLauncher,
        AgentChildTrajectoryRecorder childTrajectoryRecorder,
        AgentChildContextFactory childContextFactory,
        int maxDelegationDepth,
        @Nullable AgentContextPacketService contextPacketService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationIdSource idSource,
        @Nullable DurableDelegationStore durableStore,
        @Nullable AgentDurableDelegationInvocationMapper durableInvocationMapper,
        @Nullable DurableDelegationProperties durableProperties
    ) {
        this.asyncDelegationRegistry = java.util.Objects.requireNonNull(
            asyncDelegationRegistry,
            "asyncDelegationRegistry"
        );
        this.backgroundChildResultReentryService = backgroundChildResultReentryService;
        this.delegationPolicy = delegationPolicy;
        this.textSanitizer = textSanitizer;
        this.childRuntimeLauncher = childRuntimeLauncher;
        this.childTrajectoryRecorder = childTrajectoryRecorder;
        this.childContextFactory = childContextFactory;
        this.idSource = java.util.Objects.requireNonNull(idSource, "idSource");
        this.maxDelegationDepth = maxDelegationDepth;
        this.contextPacketService = contextPacketService;
        this.backgroundSupervisor = java.util.Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.durableStore = durableStore;
        this.durableInvocationMapper = durableInvocationMapper;
        this.durableProperties = durableProperties;
    }

    void configureBackgroundAuthorization(BackgroundAuthorizationService service) {
        this.backgroundAuthorizationService = java.util.Objects.requireNonNull(service, "service");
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
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable = durableEnabled()
            ? durableInvocationMapper.stableCoordinates(state, DelegationKind.BACKGROUND_CHILD, null)
            : null;
        UUID childExecutionId = stable == null
            ? java.util.Objects.requireNonNull(
                idSource.next("background-child-execution:" + parentExecutionId + ":" + target),
                "generated childExecutionId"
            )
            : stable.childExecutionId();
        UUID childRunId = stable == null
            ? AgentChildContextFactory.nextRunId(
                idSource,
                "background-child-run:" + parentExecutionId + ":" + target,
                state,
                childExecutionId)
            : stable.childRunId();
        Mono<AgentContext> childContextMono = childContextFactory.create(
            decision, state, parentExecutionId, childRunId, childExecutionId,
            approvalSatisfied, approvalId);
        Mono<AgentRuntimeObservation> create = childContextMono
            .flatMap(childContext -> startBackground(
                decision, state, parentExecutionId, approvalSatisfied, approvalId,
                target, childExecutionId, childContext
            ))
            .onErrorResume(error -> Mono.just(contextPacketFailure(error, target)));
        if (stable == null) {
            return create;
        }
        return durableStore.findByDelegationKey(stable.stableKey())
            .flatMap(handle -> durableStore.findCommand(handle.handleId())
                .doOnNext(snapshot -> durableInvocationMapper.verifyExistingAuthority(snapshot, state))
                .thenReturn(durableStartedObservation(
                    handle,
                    target,
                    parentExecutionId,
                    handle.topology().childExecutionId(),
                    approvalSatisfied,
                    approvalId
                )))
            .switchIfEmpty(create);
    }

    private Mono<AgentRuntimeObservation> startBackground(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        String target,
        UUID childExecutionId,
        AgentContext childContext
    ) {
        if (durableEnabled()) {
            return startDurableBackground(
                decision,
                state,
                parentExecutionId,
                approvalSatisfied,
                approvalId,
                target,
                childExecutionId,
                childContext
            );
        }
        AgentAsyncDelegationRegistry.Registration registration = asyncDelegationRegistry.register(
            parentExecutionId,
            childExecutionId,
            target,
            textSanitizer.sanitizedSubtask(decision, state),
            durableDelegationMetadata(decision, state, approvalSatisfied, approvalId, childContext)
        );
        if (!registration.accepted()) {
            AgentRuntimeObservation rejected = failure("DELEGATE_TASK", "Фоновое делегирование отклонено: достигнут лимит активных дочерних задач.", backgroundCapacityDetails(
                target,
                parentExecutionId,
                childExecutionId,
                registration
            ));
            return asyncDelegationRegistry.persistBeforeBackgroundLaunch(registration.entry()).thenReturn(rejected);
        }
        return asyncDelegationRegistry.persistBeforeBackgroundLaunch(registration.entry())
            .then(Mono.deferContextual(contextView -> Mono.fromSupplier(() ->
                launchPersistedBackground(
                    decision,
                    state,
                    parentExecutionId,
                    approvalSatisfied,
                    approvalId,
                    target,
                    childExecutionId,
                    childContext,
                    registration,
                    contextView
                ))))
            .onErrorResume(error -> {
                AgentRuntimeObservation rejected = contextPacketFailure(error, target);
                return asyncDelegationRegistry.failPersisted(registration.entry().handleId(), rejected)
                        .thenReturn(rejected);
            });
    }

    private Mono<AgentRuntimeObservation> startDurableBackground(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        String target,
        UUID childExecutionId,
        AgentContext childContext
    ) {
        DelegationCommand command = durableInvocationMapper.childCommand(
            DelegationKind.BACKGROUND_CHILD,
            decision,
            state,
            parentExecutionId,
            childExecutionId,
            childContext,
            textSanitizer.delegatedRuntimeQuery(target, decision, state),
            textSanitizer.delegatedContext(target, decision, state),
            textSanitizer.sanitizedSubtask(decision, state),
            null,
            null,
            null,
            Instant.EPOCH,
            durableProperties.getMaxAttempts()
        );
        return admitOrJoin(command)
            .map(handle -> durableStartedObservation(
                handle,
                target,
                parentExecutionId,
                childExecutionId,
                approvalSatisfied,
                approvalId
            ));
    }

    private Mono<DelegationHandle> admitOrJoin(DelegationCommand command) {
        return durableStore.enqueue(command)
            .onErrorResume(DelegationIdempotencyConflictException.class, ignored ->
                durableStore.findByDelegationKey(command.delegationKey())
                    .flatMap(existing -> durableStore.findCommand(existing.handleId())
                        .filter(snapshot -> durableInvocationMapper.authorityEquivalent(command, snapshot))
                        .switchIfEmpty(Mono.error(ignored))
                        .thenReturn(existing)));
    }

    private AgentRuntimeObservation durableStartedObservation(
        DelegationHandle handle,
        String target,
        UUID parentExecutionId,
        UUID childExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("asyncDelegationHandleId", handle.handleId().toString());
        details.put("delegationKey", handle.delegationKey());
        details.put("target", target);
        details.put("parentExecutionId", parentExecutionId.toString());
        details.put("childExecutionId", childExecutionId.toString());
        details.put("status", handle.status().name());
        details.put("background", true);
        details.put("durable", true);
        details.put("approvalSatisfied", approvalSatisfied);
        if (approvalId != null && !approvalId.isBlank()) {
            details.put("approvalId", AgentRuntimeRedactor.redactText(approvalId));
        }
        String acknowledgement = backgroundAcknowledgement(details);
        return new AgentRuntimeObservation(
            "DELEGATE_TASK",
            AgentRuntimeObservation.Status.SUCCESS,
            acknowledgement,
            details,
            "tool",
            "DELEGATE_TASK",
            acknowledgement,
            acknowledgement + " Continue without waiting for the late result."
        );
    }

    private boolean durableEnabled() {
        return durableStore != null
            && durableInvocationMapper != null
            && durableProperties != null
            && durableProperties.isEnabled();
    }

    private AgentRuntimeObservation launchPersistedBackground(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        String target,
        UUID childExecutionId,
        AgentContext childContext,
        AgentAsyncDelegationRegistry.Registration registration,
        ContextView contextView
    ) {
        AgentContext backgroundChildContext = withAsyncDelegationHandle(childContext, registration.entry());
        UUID asyncDelegationHandleId = registration.entry().handleId();
        Mono<AgentRuntimeObservation> childRun = Mono.defer(() ->
            childRuntimeLauncher.execute(decision, state, target, parentExecutionId, childExecutionId, backgroundChildContext)
        );
        Mono<Void> backgroundRun = delayIfRequested(childRun, decision)
            .takeUntilOther(asyncDelegationRegistry.cancelSignal(asyncDelegationHandleId))
            .flatMap(observation -> childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                .then(asyncDelegationRegistry.completeRunningPersisted(asyncDelegationHandleId, observation))
                .flatMap(ignored -> publishBackgroundResult(
                    decision,
                    state,
                    parentExecutionId,
                    childExecutionId,
                    asyncDelegationHandleId,
                    target,
                    observation
                )))
            .then();
        Mono<Void> authorizedBackgroundRun = authorizeDetachedBackground(contextView, backgroundRun)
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
                    .then(asyncDelegationRegistry.failRunningPersisted(asyncDelegationHandleId, observation))
                    .flatMap(ignored -> publishBackgroundResult(
                        decision,
                        state,
                        parentExecutionId,
                        childExecutionId,
                        asyncDelegationHandleId,
                        target,
                        observation
                    ));
            })
            .then();
        backgroundSupervisor.launch(
                "async-delegation:" + asyncDelegationHandleId,
                authorizedBackgroundRun.subscribeOn(Schedulers.boundedElastic()),
                contextView
        );
        return startedObservation(decision, state, parentExecutionId, childExecutionId, target, registration, approvalSatisfied, approvalId);
    }

    private Mono<Void> authorizeDetachedBackground(ContextView contextView, Mono<Void> backgroundRun) {
        BackgroundAuthorizationLease accessLease = contextView == null
                ? null : contextView.getOrDefault(BackgroundAuthorizationLease.class, null);
        if (accessLease != null) {
            if (backgroundAuthorizationService == null) {
                return Mono.error(new IllegalStateException(
                        "Background authorization service is unavailable for delegated work"));
            }
            return backgroundAuthorizationService.authorizeStreamingSideEffect(
                            accessLease,
                            () -> backgroundRun)
                    .then();
        }
        RequestIdentity identity = contextView == null
                ? null : contextView.getOrDefault(RequestIdentity.CONTEXT_KEY, null);
        if (backgroundAuthorizationService != null
                && (identity == null || identity.trustLevel() != RequestIdentity.TrustLevel.SERVER_INTERNAL)) {
            return Mono.error(new IllegalStateException(
                    "Detached human delegation has no IAM access lease"));
        }
        return backgroundRun;
    }

    private AgentRuntimeObservation contextPacketFailure(Throwable error, String target) {
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("target", target == null ? "" : target);
        details.put("contextPacketRejected", error instanceof AgentContextPacketException);
        details.put("failureCode", error instanceof AgentContextPacketException packetError
            ? packetError.failureCode().name()
            : "CHILD_CONTEXT_CREATION_FAILED");
        return failure("DELEGATE_TASK", errorMessage(error), details);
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

    private Map<String, Object> durableDelegationMetadata(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        AgentContext childContext
    ) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>(
            asyncDelegationMetadata(decision, state, approvalSatisfied, approvalId).toMap()
        );
        if (contextPacketService != null && contextPacketService.enabled()) {
            Object rawPacket = childContext == null || childContext.payload() == null
                ? null : childContext.payload().get(AgentContextPacketService.CONTEXT_KEY);
            AgentDurableContextPacketSnapshot snapshot = contextPacketService.durableSnapshot(rawPacket);
            metadata.put(AgentDurableContextPacketSnapshot.METADATA_KEY, snapshot);
        }
        return metadata;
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
