package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationCommand;
import com.svedentsov.qa.orchestration.runtime.delegation.AgentDurableDelegationExecutionCoordinator;
import com.svedentsov.qa.orchestration.runtime.delegation.AgentDurableDelegationInvocationMapper;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationKind;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationProperties;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationStore;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

/**
 * Сервис делегирования задач подагентам.
 *
 * <p>Отвечает за запуск дочерней агентской среды, ограничение глубины делегирования,
 * leaf-политику, запись дочерних траекторий, фоновый повторный вход результата в чат
 * и ограниченное параллельное разветвление. Класс пока содержит несколько
 * ответственностей и должен быть разрезан на сервисы запуска, фонового выполнения,
 * параллельного выполнения, траекторий и санитарной обработки в рамках плана рефакторинга.</p>
 */
@Service
public class AgentSubtaskService {

    public static final String DELEGATED_RUNTIME_KEY = "agentRuntimeDelegated";
    public static final String DELEGATION_DEPTH_KEY = "agentRuntimeDelegationDepth";
    public static final String MAX_DELEGATION_DEPTH_KEY = "agentRuntimeMaxDelegationDepth";
    public static final String DELEGATED_APPROVAL_SATISFIED_KEY = "agentRuntimeDelegatedApprovalSatisfied";
    public static final String DELEGATED_APPROVAL_TARGET_KEY = "agentRuntimeDelegatedApprovalTarget";
    public static final String DELEGATED_APPROVAL_ID_KEY = "agentRuntimeDelegatedApprovalId";

    private static final int MAX_DELEGATION_DEPTH = 1;
    private static final int MAX_PARALLEL_DELEGATIONS = 4;
    private final AgentDelegationPolicy delegationPolicy;
    private final OrchestrationIdSource idSource;
    private final AgentDelegationTextSanitizer textSanitizer = new AgentDelegationTextSanitizer();
    private final AgentChildRuntimeResultMapper childResultMapper = new AgentChildRuntimeResultMapper();
    private final AgentChildTrajectoryRecorder childTrajectoryRecorder;
    private final AgentChildRuntimeLauncher childRuntimeLauncher;
    private final AgentChildContextFactory childContextFactory;
    private final AgentBackgroundDelegationService backgroundDelegationService;
    private final AgentParallelDelegationService parallelDelegationService;
    @Nullable
    private final DurableDelegationStore durableStore;
    @Nullable
    private final AgentDurableDelegationInvocationMapper durableInvocationMapper;
    @Nullable
    private final AgentDurableDelegationExecutionCoordinator durableCoordinator;
    @Nullable
    private final DurableDelegationProperties durableProperties;

    public AgentSubtaskService(
        AgentPipelineExecutionService orchestratorService,
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        @Nullable AgentRuntimeTrajectoryService trajectoryService,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        AgentDelegationPolicy delegationPolicy,
        AgentContextPacketService contextPacketService,
        OrchestrationIdSource idSource
    ) {
        this(
            orchestratorService,
            runtimeServiceProvider,
            trajectoryService,
            backgroundChildResultReentryService,
            asyncDelegationRegistry,
            delegationPolicy,
            contextPacketService,
            new OrchestrationBackgroundProcessSupervisor(),
            idSource
        );
    }

    @Autowired
    void configureBackgroundAuthorization(BackgroundAuthorizationService service) {
        backgroundDelegationService.configureBackgroundAuthorization(service);
    }

    public AgentSubtaskService(
        AgentPipelineExecutionService orchestratorService,
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        @Nullable AgentRuntimeTrajectoryService trajectoryService,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        AgentDelegationPolicy delegationPolicy,
        AgentContextPacketService contextPacketService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationIdSource idSource
    ) {
        this(
            orchestratorService,
            runtimeServiceProvider,
            trajectoryService,
            backgroundChildResultReentryService,
            asyncDelegationRegistry,
            delegationPolicy,
            contextPacketService,
            backgroundSupervisor,
            idSource,
            null,
            null,
            null,
            null
        );
    }

    @Autowired
    public AgentSubtaskService(
        AgentPipelineExecutionService orchestratorService,
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        @Nullable AgentRuntimeTrajectoryService trajectoryService,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        AgentDelegationPolicy delegationPolicy,
        AgentContextPacketService contextPacketService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationIdSource idSource,
        Optional<DurableDelegationStore> durableStore,
        Optional<AgentDurableDelegationInvocationMapper> durableInvocationMapper,
        Optional<AgentDurableDelegationExecutionCoordinator> durableCoordinator,
        Optional<DurableDelegationProperties> durableProperties
    ) {
        AgentAsyncDelegationRegistry resolvedAsyncDelegationRegistry = java.util.Objects.requireNonNull(
            asyncDelegationRegistry,
            "asyncDelegationRegistry"
        );
        OrchestrationIdSource resolvedIdSource = java.util.Objects.requireNonNull(idSource, "idSource");
        this.idSource = resolvedIdSource;
        this.durableStore = durableStore == null ? null : durableStore.orElse(null);
        this.durableInvocationMapper = durableInvocationMapper == null ? null : durableInvocationMapper.orElse(null);
        this.durableCoordinator = durableCoordinator == null ? null : durableCoordinator.orElse(null);
        this.durableProperties = durableProperties == null ? null : durableProperties.orElse(null);
        this.delegationPolicy = delegationPolicy == null ? new AgentDelegationPolicy() : delegationPolicy;
        this.childTrajectoryRecorder = new AgentChildTrajectoryRecorder(trajectoryService, textSanitizer, childResultMapper);
        this.childRuntimeLauncher = new AgentChildRuntimeLauncher(runtimeServiceProvider, textSanitizer, childResultMapper, contextPacketService);
        this.childContextFactory = new AgentChildContextFactory(this.delegationPolicy, textSanitizer, MAX_DELEGATION_DEPTH, contextPacketService);
        this.parallelDelegationService = new AgentParallelDelegationService(
            this.delegationPolicy,
            textSanitizer,
            childRuntimeLauncher,
            childTrajectoryRecorder,
            childContextFactory,
            MAX_DELEGATION_DEPTH,
            MAX_PARALLEL_DELEGATIONS,
            this.durableStore,
            this.durableInvocationMapper,
            this.durableCoordinator,
            this.durableProperties
        );
        this.backgroundDelegationService = new AgentBackgroundDelegationService(
            resolvedAsyncDelegationRegistry,
            backgroundChildResultReentryService,
            this.delegationPolicy,
            textSanitizer,
            childRuntimeLauncher,
            childTrajectoryRecorder,
            childContextFactory,
            MAX_DELEGATION_DEPTH,
            contextPacketService,
            backgroundSupervisor,
            resolvedIdSource,
            this.durableStore,
            this.durableInvocationMapper,
            this.durableProperties
        );
    }

    public AgentSubtaskService(
        AgentPipelineExecutionService orchestratorService,
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        @Nullable AgentRuntimeTrajectoryService trajectoryService,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        AgentDelegationPolicy delegationPolicy,
        OrchestrationIdSource idSource
    ) {
        this(
            orchestratorService,
            runtimeServiceProvider,
            trajectoryService,
            backgroundChildResultReentryService,
            asyncDelegationRegistry,
            delegationPolicy,
            null,
            idSource
        );
    }

    public AgentSubtaskService(
        AgentPipelineExecutionService orchestratorService,
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
        @Nullable AgentRuntimeTrajectoryService trajectoryService,
        @Nullable AgentBackgroundChildResultReentryService backgroundChildResultReentryService,
        AgentAsyncDelegationRegistry asyncDelegationRegistry,
        OrchestrationIdSource idSource
    ) {
        this(
            orchestratorService,
            runtimeServiceProvider,
            trajectoryService,
            backgroundChildResultReentryService,
            asyncDelegationRegistry,
            new AgentDelegationPolicy(),
            idSource
        );
    }

    /**
     * Запускает синхронное делегирование: родительский ход ждет итог дочерней
     * агентской среды и получает одно наблюдение.
     */
    public Mono<AgentRuntimeObservation> delegate(AgentRuntimeDecision decision, AgentRuntimeState state, UUID parentExecutionId) {
        return delegate(decision, state, parentExecutionId, false, null);
    }

    /**
     * Запускает синхронное делегирование с учетом уже удовлетворенного approval.
     *
     * <p>Используется при resume после подтверждения, чтобы дочерний агент не
     * создавал повторный approval для того же целевого действия.</p>
     */
    public Mono<AgentRuntimeObservation> delegate(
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
                AgentSubtaskFailureDetails.missingTarget().toMap()
            ));
        }
        Optional<AgentRuntimeObservation> policyBlock = delegationPolicy.denyIfBlocked(decision, state, parentExecutionId, false, false);
        if (policyBlock.isPresent()) {
            return Mono.just(policyBlock.get());
        }
        if (AgentRuntimeDelegationDepth.from(state) >= MAX_DELEGATION_DEPTH) {
            return Mono.just(failure(
                "DELEGATE_TASK",
                "Достигнут лимит глубины вложенного делегирования подагентам.",
                AgentSubtaskFailureDetails
                    .maxDepth(target, parentExecutionId, AgentRuntimeDelegationDepth.from(state), MAX_DELEGATION_DEPTH)
                    .toMap()
            ));
        }
        if (durableEnabled()) {
            return delegateDurably(
                decision,
                state,
                parentExecutionId,
                approvalSatisfied,
                approvalId,
                target
            );
        }
        UUID childExecutionId = java.util.Objects.requireNonNull(
            idSource.next("child-execution:" + parentExecutionId + ":" + target),
            "generated childExecutionId"
        );
        UUID childRunId = AgentChildContextFactory.nextRunId(
            idSource,
            "child-run:" + parentExecutionId + ":" + target,
            state,
            childExecutionId
        );
        return childContextFactory.create(
                decision, state, parentExecutionId, childRunId, childExecutionId,
                approvalSatisfied, approvalId)
            .flatMap(childContext -> childRuntimeLauncher.execute(decision, state, target, parentExecutionId, childExecutionId, childContext))
            .flatMap(observation -> childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                .thenReturn(observation))
            .onErrorResume(error -> {
                Map<String, Object> failureDetails = new java.util.LinkedHashMap<>(
                    AgentSubtaskFailureDetails
                        .childExecutionError(target, parentExecutionId, childExecutionId, error)
                        .toMap()
                );
                if (error instanceof AgentContextPacketException packetError) {
                    failureDetails.put("failureCode", packetError.failureCode().name());
                    failureDetails.put("contextPacketRejected", true);
                }
                AgentRuntimeObservation observation = failure(
                    "subagent:" + target,
                    errorMessage(error),
                    failureDetails
                );
                return childTrajectoryRecorder.record(decision, state, parentExecutionId, childExecutionId, target, observation)
                    .thenReturn(observation);
            });
    }

    private Mono<AgentRuntimeObservation> delegateDurably(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        String target
    ) {
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
            durableInvocationMapper.stableCoordinates(
            state,
            DelegationKind.DIRECT_CHILD,
            null
        );
        UUID childExecutionId = stable.childExecutionId();
        Mono<com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle> admission =
            childContextFactory.create(
                decision,
                state,
                parentExecutionId,
                stable.childRunId(),
                childExecutionId,
                approvalSatisfied,
                approvalId
            )
            .flatMap(childContext -> {
                DelegationCommand command = durableInvocationMapper.childCommand(
                    DelegationKind.DIRECT_CHILD,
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
                return durableStore.enqueue(command)
                    .onErrorResume(
                        com.svedentsov.qa.orchestration.runtime.delegation
                            .DelegationIdempotencyConflictException.class,
                        ignored -> durableStore.findByDelegationKey(command.delegationKey())
                            .flatMap(existing -> durableStore.findCommand(existing.handleId())
                                .filter(snapshot -> durableInvocationMapper.authorityEquivalent(
                                    command,
                                    snapshot
                                ))
                                .switchIfEmpty(Mono.error(ignored))
                                .thenReturn(existing))
                    );
            });
        return durableStore.findByDelegationKey(stable.stableKey())
            .flatMap(handle -> durableStore.findCommand(handle.handleId())
                .doOnNext(snapshot -> durableInvocationMapper.verifyExistingAuthority(snapshot, state))
                .thenReturn(handle))
            .switchIfEmpty(admission)
            .flatMap(this::executeOrJoinDirect)
            .flatMap(observation -> childTrajectoryRecorder.record(
                    decision,
                    state,
                    parentExecutionId,
                    childExecutionId,
                    target,
                    observation
                )
                .thenReturn(observation))
            .onErrorResume(error -> {
                Map<String, Object> details = new java.util.LinkedHashMap<>();
                details.put("target", target);
                details.put("parentExecutionId", parentExecutionId);
                details.put("childExecutionId", childExecutionId);
                details.put("durable", true);
                details.put("failureCode", error instanceof AgentContextPacketException packet
                    ? packet.failureCode().name()
                    : "DURABLE_DIRECT_DELEGATION_FAILED");
                AgentRuntimeObservation observation = failure(
                    "subagent:" + target,
                    errorMessage(error),
                    details
                );
                return childTrajectoryRecorder.record(
                        decision,
                        state,
                        parentExecutionId,
                        childExecutionId,
                        target,
                        observation
                    )
                    .thenReturn(observation);
            });
    }

    private Mono<AgentRuntimeObservation> executeOrJoinDirect(
        com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle handle
    ) {
        if (handle.status().terminal()) {
            return durableStore.findResult(handle.handleId())
                .map(durableCoordinator::observation)
                .switchIfEmpty(Mono.just(inProgressObservation(handle, false)));
        }
        return durableCoordinator.databaseNow()
            .flatMap(databaseNow -> durableStore.claim(
                handle.handleId(),
                durableProperties.getWorkerId() + ":direct",
                databaseNow,
                durableProperties.getLeaseDuration()
            ))
            .flatMap(durableCoordinator::execute)
            .map(AgentDurableDelegationExecutionCoordinator.ExecutedDelegation::observation)
            .switchIfEmpty(durableCoordinator.awaitResult(
                handle.handleId(),
                durableProperties.getLeaseDuration().multipliedBy(2)
            ))
            .switchIfEmpty(Mono.just(inProgressObservation(handle, true)));
    }

    private AgentRuntimeObservation inProgressObservation(
        com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle handle,
        boolean retryable
    ) {
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("handleId", handle.handleId());
        details.put("status", handle.status().name());
        details.put("durable", true);
        details.put("inProgress", !handle.status().terminal());
        details.put("retryable", retryable);
        return new AgentRuntimeObservation(
            "DELEGATE_TASK",
            retryable
                ? AgentRuntimeObservation.Status.UNSUPPORTED
                : AgentRuntimeObservation.Status.FAILURE,
            retryable
                ? "The exact delegated execution is still in progress; retry with the same handle."
                : "The durable delegated execution ended without a child result.",
            details
        );
    }

    private boolean durableEnabled() {
        return durableStore != null
            && durableInvocationMapper != null
            && durableCoordinator != null
            && durableProperties != null
            && durableProperties.isEnabled();
    }

    /**
     * Запускает дочернюю агентскую среду в фоне и сразу возвращает родителю долговременный
     * дескриптор.
     *
     * <p>Поздний результат публикуется отдельным сообщением в исходный чат.
     * Реестр сейчас хранится в памяти, поэтому критичные production-сценарии должны
     * перейти на долговременное хранилище или явно принимать потерю состояния при
     * рестарте.</p>
     */
    public Mono<AgentRuntimeObservation> delegateInBackground(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        return backgroundDelegationService.delegate(decision, state, parentExecutionId, approvalSatisfied, approvalId);
    }

    /**
     * Выполняет ограниченное параллельное разветвление по нескольким подагентам и
     * собирает агрегированное наблюдение для родительской агентской среды.
     */
    public Mono<AgentRuntimeObservation> delegateParallel(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        return parallelDelegationService.delegate(decision, state, parentExecutionId, approvalSatisfied, approvalId);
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
}
