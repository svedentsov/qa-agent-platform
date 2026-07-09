package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.execution.AgentParallelDelegationFailureDetails;

import com.svedentsov.qa.orchestration.runtime.execution.AgentParallelDelegationTargets;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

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

    AgentParallelDelegationService(
            AgentDelegationPolicy delegationPolicy,
            AgentDelegationTextSanitizer textSanitizer,
            AgentChildRuntimeLauncher childRuntimeLauncher,
            AgentChildTrajectoryRecorder childTrajectoryRecorder,
            AgentChildContextFactory childContextFactory,
            int maxDelegationDepth,
            int maxParallelDelegations
    ) {
        this.delegationPolicy = delegationPolicy;
        this.textSanitizer = textSanitizer;
        this.childRuntimeLauncher = childRuntimeLauncher;
        this.childTrajectoryRecorder = childTrajectoryRecorder;
        this.childContextFactory = childContextFactory;
        this.maxDelegationDepth = maxDelegationDepth;
        this.maxParallelDelegations = maxParallelDelegations;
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

        List<ParallelChild> children = new ArrayList<>();
        for (int index = 0; index < targets.size(); index++) {
            String target = targets.get(index);
            UUID childExecutionId = UUID.randomUUID();
            AgentRuntimeDecision childDecision = AgentParallelChildDecisionRequest
                    .from(decision, textSanitizer, target, index, targets.size())
                    .toDecision();
            AgentContext childContext = childContextFactory.create(childDecision, state, parentExecutionId, childExecutionId, approvalSatisfied, approvalId);
            children.add(new ParallelChild(index, target, targets.size(), childExecutionId, childDecision, childContext));
        }

        return Flux.fromIterable(children)
                .flatMap(child -> executeParallelChild(child, state, parentExecutionId)
                                .subscribeOn(Schedulers.boundedElastic()),
                        Math.min(children.size(), maxParallelDelegations))
                .collectList()
                .map(observations -> parallelAggregateObservation(decision, parentExecutionId, targets.asList(), observations, approvalSatisfied, approvalId));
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
