package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.execution.AgentParallelDelegationFailureDetails;
import com.svedentsov.qa.orchestration.runtime.execution.AgentParallelDelegationTargets;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationAdmission;
import com.svedentsov.qa.orchestration.runtime.delegation.AgentDurableDelegationExecutionCoordinator;
import com.svedentsov.qa.orchestration.runtime.delegation.AgentDurableDelegationInvocationMapper;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationCommand;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationHandle;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationKind;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationOutcome;
import com.svedentsov.qa.orchestration.runtime.delegation.ParallelDelegationAdmission;
import com.svedentsov.qa.orchestration.runtime.delegation.ParallelDelegationHandles;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationProperties;
import com.svedentsov.qa.orchestration.runtime.delegation.DurableDelegationStore;
import com.svedentsov.qa.orchestration.runtime.delegation.DelegationIdempotencyConflictException;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import java.util.stream.IntStream;

/**
 * Выполняет ограниченный параллельный fan-out по нескольким подагентам.
 */
final class AgentParallelDelegationService {

    private final AgentDelegationPolicy delegationPolicy;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final AgentChildRuntimeLauncher childRuntimeLauncher;
    private final AgentChildTrajectoryRecorder childTrajectoryRecorder;
    private final AgentChildContextFactory childContextFactory;
    private final int maxDelegationDepth;
    private final int maxParallelDelegations;
    @Nullable
    private final DurableDelegationStore durableStore;
    @Nullable
    private final AgentDurableDelegationInvocationMapper durableInvocationMapper;
    @Nullable
    private final AgentDurableDelegationExecutionCoordinator durableCoordinator;
    @Nullable
    private final DurableDelegationProperties durableProperties;

    AgentParallelDelegationService(
        AgentDelegationPolicy delegationPolicy,
        AgentDelegationTextSanitizer textSanitizer,
        AgentChildRuntimeLauncher childRuntimeLauncher,
        AgentChildTrajectoryRecorder childTrajectoryRecorder,
        AgentChildContextFactory childContextFactory,
        int maxDelegationDepth,
        int maxParallelDelegations
    ) {
        this(
            delegationPolicy,
            textSanitizer,
            childRuntimeLauncher,
            childTrajectoryRecorder,
            childContextFactory,
            maxDelegationDepth,
            maxParallelDelegations,
            null,
            null,
            null,
            null
        );
    }

    AgentParallelDelegationService(
        AgentDelegationPolicy delegationPolicy,
        AgentDelegationTextSanitizer textSanitizer,
        AgentChildRuntimeLauncher childRuntimeLauncher,
        AgentChildTrajectoryRecorder childTrajectoryRecorder,
        AgentChildContextFactory childContextFactory,
        int maxDelegationDepth,
        int maxParallelDelegations,
        @Nullable DurableDelegationStore durableStore,
        @Nullable AgentDurableDelegationInvocationMapper durableInvocationMapper,
        @Nullable AgentDurableDelegationExecutionCoordinator durableCoordinator,
        @Nullable DurableDelegationProperties durableProperties
    ) {
        this.delegationPolicy = delegationPolicy;
        this.textSanitizer = textSanitizer;
        this.childRuntimeLauncher = childRuntimeLauncher;
        this.childTrajectoryRecorder = childTrajectoryRecorder;
        this.childContextFactory = childContextFactory;
        this.maxDelegationDepth = maxDelegationDepth;
        this.maxParallelDelegations = maxParallelDelegations;
        this.durableStore = durableStore;
        this.durableInvocationMapper = durableInvocationMapper;
        this.durableCoordinator = durableCoordinator;
        this.durableProperties = durableProperties;
    }

    Mono<AgentRuntimeObservation> delegate(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        AgentParallelDelegationTargets targets = AgentParallelDelegationTargets.from(decision);
        if (targets.size() < 2) {
            return Mono.just(failure(
                "DELEGATE_TASK",
                "Для параллельного делегирования нужны минимум два целевых подагента.",
                AgentParallelDelegationFailureDetails.insufficientTargets(targets.size()).toMap()
            ));
        }
        if (targets.exceeds(maxParallelDelegations)) {
            return Mono.just(failure(
                "DELEGATE_TASK",
                "Превышен лимит целей параллельного делегирования.",
                AgentParallelDelegationFailureDetails.tooManyTargets(targets.size(), maxParallelDelegations).toMap()
            ));
        }
        Optional<AgentRuntimeObservation> policyBlock = delegationPolicy.denyIfBlocked(decision, state, parentExecutionId, false, true);
        if (policyBlock.isPresent()) {
            return Mono.just(policyBlock.get());
        }
        if (AgentRuntimeDelegationDepth.from(state) >= maxDelegationDepth) {
            int currentDepth = AgentRuntimeDelegationDepth.from(state);
            return Mono.just(failure(
                "DELEGATE_TASK",
                "Достигнут лимит глубины вложенного делегирования подагентам.",
                AgentParallelDelegationFailureDetails
                    .maxDepth(targets.asList(), parentExecutionId, currentDepth, maxDelegationDepth)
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
                targets
            ).onErrorResume(error -> {
                Map<String, Object> details = new java.util.LinkedHashMap<>();
                details.put("parallel", true);
                details.put("durable", true);
                details.put("failureCode", "DURABLE_PARALLEL_DELEGATION_FAILED");
                return Mono.just(failure("DELEGATE_TASK", errorMessage(error), details));
            });
        }

        return Flux.range(0, targets.size())
            .concatMap(index -> createParallelChild(
                decision, state, parentExecutionId, approvalSatisfied, approvalId,
                targets, index
            ))
            .collectList()
            .flatMapMany(children -> Flux.fromIterable(children)
                .flatMap(child -> executeParallelChild(child, state, parentExecutionId)
                        .subscribeOn(Schedulers.boundedElastic()),
                    Math.min(children.size(), maxParallelDelegations)))
            .collectList()
            .map(this::orderedParallelObservations)
            .map(observations -> parallelAggregateObservation(
                decision, parentExecutionId, targets.asList(), observations,
                approvalSatisfied, approvalId
            ))
            .onErrorResume(error -> {
                Map<String, Object> details = new java.util.LinkedHashMap<>();
                details.put("parallel", true);
                details.put("contextPacketRejected", error instanceof AgentContextPacketException);
                details.put("failureCode", error instanceof AgentContextPacketException packetError
                    ? packetError.failureCode().name()
                    : "CHILD_CONTEXT_CREATION_FAILED");
                return Mono.just(failure("DELEGATE_TASK", errorMessage(error), details));
            });
    }

    private Mono<AgentRuntimeObservation> delegateDurably(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        AgentParallelDelegationTargets targets
    ) {
        String groupKey = durableInvocationMapper.stableCoordinates(
            state,
            DelegationKind.PARALLEL_GROUP,
            null
        ).stableKey();
        UUID requestedGroupHandleId = UUID.randomUUID();
        Instant admittedAt = Instant.EPOCH;
        DelegationAdmission group = new DelegationAdmission(
            requestedGroupHandleId,
            durableInvocationMapper.parallelGroupCommand(
                state,
                parentExecutionId,
                targets.size(),
                admittedAt,
                durableProperties.getMaxAttempts()
            )
        );
        Mono<AgentRuntimeObservation> admission = Flux.range(0, targets.size())
            .concatMap(index -> prepareDurableChild(
                decision,
                state,
                parentExecutionId,
                approvalSatisfied,
                approvalId,
                targets,
                requestedGroupHandleId,
                admittedAt,
                index
            ))
            .collectList()
            .flatMap(children -> durableStore.enqueueParallel(new ParallelDelegationAdmission(
                        group,
                        children.stream().map(DurableParallelChild::admission).toList()
                    ))
                .onErrorResume(DelegationIdempotencyConflictException.class, ignored ->
                    reloadEquivalentParallel(groupKey, children, ignored))
                .flatMap(handles -> executeDurableParallel(
                    decision,
                    state,
                    parentExecutionId,
                    approvalSatisfied,
                    approvalId,
                    targets,
                    children,
                    handles
                )));
        return durableStore.findByDelegationKey(groupKey)
            .flatMap(existingGroup -> existingParallelChildren(
                decision,
                state,
                parentExecutionId,
                approvalSatisfied,
                approvalId,
                targets,
                existingGroup
            ))
            .switchIfEmpty(admission);
    }

    private Mono<ParallelDelegationHandles> reloadEquivalentParallel(
        String groupKey,
        List<DurableParallelChild> requestedChildren,
        Throwable conflict
    ) {
        return durableStore.findByDelegationKey(groupKey)
            .flatMap(group -> durableStore.listParallelChildren(group.handleId())
                .collectList()
                .flatMap(storedChildren -> {
                    if (storedChildren.size() != requestedChildren.size()) {
                        return Mono.error(conflict);
                    }
                    return Flux.range(0, requestedChildren.size())
                        .concatMap(index -> durableStore.findCommand(
                                storedChildren.get(index).handleId())
                            .filter(snapshot -> durableInvocationMapper.authorityEquivalent(
                                requestedChildren.get(index).admission().command(),
                                snapshot
                            )))
                        .count()
                        .flatMap(matches -> matches == requestedChildren.size()
                            ? Mono.just(new ParallelDelegationHandles(group, storedChildren))
                            : Mono.error(conflict));
                }));
    }

    private Mono<AgentRuntimeObservation> existingParallelChildren(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        AgentParallelDelegationTargets targets,
        DelegationHandle group
    ) {
        List<DurableParallelChild> descriptors = IntStream.range(0, targets.size())
            .mapToObj(index -> durableChildDescriptor(decision, state, targets, index))
            .toList();
        return durableStore.listParallelChildren(group.handleId())
            .collectList()
            .flatMap(handles -> {
                if (handles.size() != descriptors.size()) {
                    return Mono.error(new IllegalStateException(
                        "existing durable parallel group has a partial child set"));
                }
                return Flux.fromIterable(handles)
                    .concatMap(handle -> durableStore.findCommand(handle.handleId())
                        .doOnNext(snapshot -> durableInvocationMapper.verifyExistingAuthority(
                            snapshot,
                            state
                        )))
                    .count()
                    .flatMap(verified -> verified != handles.size()
                        ? Mono.error(new IllegalStateException(
                            "existing durable parallel group is missing child commands"))
                        : group.status().terminal()
                        ? durableStore.findResult(group.handleId())
                            .map(durableCoordinator::observation)
                            .switchIfEmpty(Mono.just(parallelInProgress(group, false)))
                        : executeDurableParallel(
                            decision,
                            state,
                            parentExecutionId,
                            approvalSatisfied,
                            approvalId,
                            targets,
                            descriptors,
                            new ParallelDelegationHandles(group, handles)
                        ));
            });
    }

    private DurableParallelChild durableChildDescriptor(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        AgentParallelDelegationTargets targets,
        int index
    ) {
        String target = targets.get(index);
        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
            .from(decision, textSanitizer, target, index, targets.size())
            .toDecision();
        UUID childExecutionId = durableInvocationMapper.stableCoordinates(
            state,
            DelegationKind.PARALLEL_CHILD,
            index
        ).childExecutionId();
        return new DurableParallelChild(index, target, childExecutionId, childDecision, null);
    }

    private Mono<DurableParallelChild> prepareDurableChild(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        AgentParallelDelegationTargets targets,
        UUID requestedGroupHandleId,
        Instant admittedAt,
        int index
    ) {
        String target = targets.get(index);
        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
            .from(decision, textSanitizer, target, index, targets.size())
            .toDecision();
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
            durableInvocationMapper.stableCoordinates(
            state,
            DelegationKind.PARALLEL_CHILD,
            index
        );
        UUID childExecutionId = stable.childExecutionId();
        return childContextFactory.create(
                childDecision,
                state,
                parentExecutionId,
                stable.childRunId(),
                childExecutionId,
                approvalSatisfied,
                approvalId
            )
            .map(context -> {
                DelegationCommand command = durableInvocationMapper.childCommand(
                    DelegationKind.PARALLEL_CHILD,
                    childDecision,
                    state,
                    parentExecutionId,
                    childExecutionId,
                    context,
                    textSanitizer.delegatedRuntimeQuery(target, childDecision, state),
                    textSanitizer.delegatedContext(target, childDecision, state),
                    textSanitizer.sanitizedSubtask(childDecision, state),
                    requestedGroupHandleId,
                    requestedGroupHandleId,
                    index,
                    admittedAt,
                    durableProperties.getMaxAttempts()
                );
                return new DurableParallelChild(
                    index,
                    target,
                    childExecutionId,
                    childDecision,
                    new DelegationAdmission(UUID.randomUUID(), command)
                );
            });
    }

    private Mono<AgentRuntimeObservation> executeDurableParallel(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        AgentParallelDelegationTargets targets,
        List<DurableParallelChild> children,
        ParallelDelegationHandles handles
    ) {
        if (children.size() != handles.children().size()) {
            return Mono.error(new IllegalStateException("durable parallel admission returned a partial child set"));
        }
        return Flux.range(0, children.size())
            .flatMap(index -> executeDurableChild(
                    children.get(index),
                    handles.children().get(index),
                    state,
                    parentExecutionId,
                    targets.size()
                ),
                Math.min(children.size(), maxParallelDelegations))
            .collectList()
            .map(this::orderedParallelObservations)
            .flatMap(observations -> {
                AgentRuntimeObservation aggregate = parallelAggregateObservation(
                    decision,
                    parentExecutionId,
                    targets.asList(),
                    observations,
                    approvalSatisfied,
                    approvalId
                );
                DelegationOutcome outcome = aggregate.status() == AgentRuntimeObservation.Status.SUCCESS
                    ? DelegationOutcome.SUCCEEDED
                    : DelegationOutcome.FAILED;
                return durableStore.find(handles.group().handleId())
                    .flatMap(currentGroup -> durableCoordinator.databaseNow()
                        .flatMap(databaseNow -> durableStore.commitParallelGroupResult(
                                currentGroup.handleId(),
                                currentGroup.optimisticVersion(),
                                durableCoordinator.resultDraft(
                                    currentGroup.handleId(),
                                    parentExecutionId,
                                    currentGroup.handleId(),
                                    outcome,
                                    aggregate
                                ),
                                databaseNow
                            )
                            .map(ignored -> aggregate)
                            .switchIfEmpty(durableStore.findResult(currentGroup.handleId())
                                .map(durableCoordinator::observation))))
                    .switchIfEmpty(durableStore.findResult(handles.group().handleId())
                        .map(durableCoordinator::observation)
                        .switchIfEmpty(Mono.just(parallelInProgress(handles.group(), true))));
            });
    }

    private Mono<AgentRuntimeObservation> executeDurableChild(
        DurableParallelChild child,
        DelegationHandle handle,
        AgentRuntimeState state,
        UUID parentExecutionId,
        int targetCount
    ) {
        Mono<AgentRuntimeObservation> exact = handle.status().terminal()
            ? durableStore.findResult(handle.handleId()).map(durableCoordinator::observation)
            : durableCoordinator.databaseNow()
                .flatMap(databaseNow -> durableStore.claim(
                    handle.handleId(),
                    durableProperties.getWorkerId() + ":parallel:" + child.index(),
                    databaseNow,
                    durableProperties.getLeaseDuration()
                ))
                .flatMap(durableCoordinator::execute)
                .map(AgentDurableDelegationExecutionCoordinator.ExecutedDelegation::observation)
                .switchIfEmpty(durableCoordinator.awaitResult(
                    handle.handleId(),
                    durableProperties.getLeaseDuration().multipliedBy(2)
                ));
        return exact
            .switchIfEmpty(Mono.just(parallelInProgress(handle, !handle.status().terminal())))
            .map(observation -> withParallelDetails(observation, child.index(), targetCount))
            .flatMap(observation -> childTrajectoryRecorder.record(
                    child.decision(),
                    state,
                    parentExecutionId,
                    child.childExecutionId(),
                    child.target(),
                    observation
                )
                .thenReturn(observation));
    }

    private List<AgentRuntimeObservation> orderedParallelObservations(
        List<AgentRuntimeObservation> observations
    ) {
        return observations.stream()
            .sorted(java.util.Comparator.comparingInt(observation -> {
                Object raw = observation.details().get("parallelChildIndex");
                return raw instanceof Number number ? number.intValue() : Integer.MAX_VALUE;
            }))
            .toList();
    }

    private AgentRuntimeObservation parallelInProgress(DelegationHandle handle, boolean retryable) {
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("handleId", handle.handleId());
        details.put("status", handle.status().name());
        details.put("durable", true);
        details.put("parallel", true);
        details.put("inProgress", !handle.status().terminal());
        details.put("retryable", retryable);
        if (handle.topology().parallelIndex() != null) {
            details.put("parallelChildIndex", handle.topology().parallelIndex());
        }
        return new AgentRuntimeObservation(
            "DELEGATE_TASK",
            retryable
                ? AgentRuntimeObservation.Status.UNSUPPORTED
                : AgentRuntimeObservation.Status.FAILURE,
            retryable
                ? "The exact parallel delegation is still in progress; retry with the same handle."
                : "The durable parallel delegation ended without a persisted aggregate.",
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

    private Mono<ParallelChild> createParallelChild(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId,
        AgentParallelDelegationTargets targets,
        int index
    ) {
        String target = targets.get(index);
        UUID childExecutionId = UUID.randomUUID();
        UUID childRunId = AgentChildContextFactory.randomRunId(state, childExecutionId);
        AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
            .from(decision, textSanitizer, target, index, targets.size())
            .toDecision();
        return childContextFactory.create(
                childDecision, state, parentExecutionId, childRunId, childExecutionId,
                approvalSatisfied, approvalId
            )
            .map(context -> new ParallelChild(
                index, target, targets.size(), childExecutionId, childDecision, context
            ));
    }

    private Mono<AgentRuntimeObservation> executeParallelChild(
        ParallelChild child,
        AgentRuntimeState state,
        UUID parentExecutionId
    ) {
        return childRuntimeLauncher.execute(child.decision(), state, child.target(), parentExecutionId, child.childExecutionId(), child.context())
            .map(observation -> withParallelDetails(observation, child.index(), child.targetCount()))
            .flatMap(observation -> childTrajectoryRecorder.record(child.decision(), state, parentExecutionId, child.childExecutionId(), child.target(), observation)
                .thenReturn(observation))
            .onErrorResume(error -> {
                AgentRuntimeObservation observation = failure(
                    "subagent:" + child.target(),
                    errorMessage(error),
                    AgentParallelChildObservationDetails.failure(
                        child.target(),
                        parentExecutionId,
                        child.childExecutionId(),
                        error,
                        child.index(),
                        child.targetCount()
                    )
                );
                return childTrajectoryRecorder.record(child.decision(), state, parentExecutionId, child.childExecutionId(), child.target(), observation)
                    .thenReturn(observation);
            });
    }

    private AgentRuntimeObservation withParallelDetails(AgentRuntimeObservation observation, int index, int targetCount) {
        return new AgentRuntimeObservation(
            observation.capabilityName(),
            observation.status(),
            observation.summary(),
            AgentParallelChildObservationDetails.from(observation, index, targetCount).toMap(),
            observation.messageRole(),
            observation.messageName(),
            observation.messageContent(),
            observation.plannerMessageContent()
        );
    }

    private AgentRuntimeObservation parallelAggregateObservation(
        AgentRuntimeDecision decision,
        UUID parentExecutionId,
        List<String> targets,
        List<AgentRuntimeObservation> observations,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        String summary = parallelSummary(observations);
        AgentParallelDelegationAggregateTraceDetails traceDetails = new AgentParallelDelegationAggregateTraceDetails(
            parentExecutionId,
            targets,
            observations,
            approvalSatisfied,
            approvalId,
            textSanitizer.sanitizedSubtask(decision, null).length()
        );
        return new AgentRuntimeObservation(
            "DELEGATE_TASK",
            traceDetails.status(),
            summary,
            traceDetails.toMap(),
            "tool",
            "DELEGATE_TASK",
            summary,
            summary
        );
    }

    private String parallelSummary(List<AgentRuntimeObservation> observations) {
        StringBuilder builder = new StringBuilder("Результаты параллельно делегированных подагентов:");
        for (AgentRuntimeObservation observation : observations) {
            String target = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(observation.details().get("target")),
                observation.capabilityName(),
                "подагент"
            );
            String summary = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                observation.summary(),
                observation.messageContent()
            );
            builder.append("\n- ")
                .append(target)
                .append(" [")
                .append(statusLabel(observation.status()))
                .append("]: ")
                .append(summary == null ? "" : summary);
        }
        return builder.toString();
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

    private int length(String value) {
        return value == null ? 0 : value.length();
    }

    private String statusLabel(AgentRuntimeObservation.Status status) {
        if (status == null) {
            return "НЕИЗВЕСТНО";
        }
        return switch (status) {
            case SUCCESS -> "УСПЕХ";
            case FAILURE -> "ОШИБКА";
            case UNSUPPORTED -> "НЕ ПОДДЕРЖАНО";
            case PENDING_APPROVAL -> "ОЖИДАЕТ ПОДТВЕРЖДЕНИЯ";
        };
    }

    private String id(UUID value) {
        return value == null ? "" : value.toString();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Хранит компактный набор данных Parallel Child, передаваемый внутри контура agent runtime.
     */
    private record DurableParallelChild(
        int index,
        String target,
        UUID childExecutionId,
        AgentRuntimeDecision decision,
        DelegationAdmission admission
    ) {
    }

    private record ParallelChild(
        int index,
        String target,
        int targetCount,
        UUID childExecutionId,
        AgentRuntimeDecision decision,
        AgentContext context
    ) {
    }
}
