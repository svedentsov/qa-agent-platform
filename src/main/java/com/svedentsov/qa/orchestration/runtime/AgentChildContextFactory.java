package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Формирует изолированный контекст дочернего агента для делегированной задачи.
 */
final class AgentChildContextFactory {

    private final AgentDelegationPolicy delegationPolicy;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final int maxDelegationDepth;
    @Nullable
    private final AgentContextPacketService contextPacketService;

    AgentChildContextFactory(
        AgentDelegationPolicy delegationPolicy,
        AgentDelegationTextSanitizer textSanitizer,
        int maxDelegationDepth
    ) {
        this(delegationPolicy, textSanitizer, maxDelegationDepth, null);
    }

    AgentChildContextFactory(
        AgentDelegationPolicy delegationPolicy,
        AgentDelegationTextSanitizer textSanitizer,
        int maxDelegationDepth,
        @Nullable AgentContextPacketService contextPacketService
    ) {
        this.delegationPolicy = delegationPolicy;
        this.textSanitizer = textSanitizer;
        this.maxDelegationDepth = maxDelegationDepth;
        this.contextPacketService = contextPacketService;
    }

    Mono<AgentContext> create(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        UUID childExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        return create(
            decision,
            state,
            parentExecutionId,
            null,
            childExecutionId,
            approvalSatisfied,
            approvalId
        );
    }

    Mono<AgentContext> create(
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID parentExecutionId,
        @Nullable UUID childRunId,
        UUID childExecutionId,
        boolean approvalSatisfied,
        @Nullable String approvalId
    ) {
        String sanitizedSubtask = textSanitizer.sanitizedSubtask(decision, state);
        Map<String, Object> payload = AgentChildContextPayload.from(
            decision,
            state,
            parentExecutionId,
            childRunId,
            childExecutionId,
            sanitizedSubtask,
            maxDelegationDepth,
            delegationPolicy.childContextMetadata(),
            approvalSatisfied,
            approvalId
        ).toMap();
        if (contextPacketService == null || !contextPacketService.enabled()) {
            return Mono.just(context(payload, state));
        }
        return contextPacketService.issueForDelegation(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                sanitizedSubtask
            )
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Signed ContextPacket issuance returned no packet while enabled"
            )))
            .map(packet -> contextPacketService.attachToChildPayload(payload, packet))
            .map(signedPayload -> context(signedPayload, state));
    }

    private AgentContext context(Map<String, Object> payload, AgentRuntimeState state) {
        Object rawCorrelation = payload.get(AgentRuntimeCorrelationIds.CONTEXT_KEY);
        AgentRuntimeCorrelationIds correlationIds = rawCorrelation instanceof AgentRuntimeCorrelationIds ids
            ? ids
            : null;
        UUID authoritativeSessionId = correlationIds != null
            ? correlationIds.sessionId()
            : state == null || state.context() == null ? null : state.context().sessionId();
        return new AgentContext(
            authoritativeSessionId,
            state == null || state.context() == null ? null : state.context().traceId(),
            payload
        );
    }

    static UUID nextRunId(
        OrchestrationIdSource idSource,
        String namespace,
        AgentRuntimeState state,
        UUID childExecutionId
    ) {
        Objects.requireNonNull(idSource, "idSource");
        for (int attempt = 0; attempt < 8; attempt++) {
            UUID candidate = Objects.requireNonNull(
                idSource.next(namespace + ":" + attempt), "generated childRunId");
            if (independentRunId(candidate, state, childExecutionId)) {
                return candidate;
            }
        }
        throw new IllegalStateException("could not assign an independent child run coordinate");
    }

    static UUID randomRunId(AgentRuntimeState state, UUID childExecutionId) {
        for (int attempt = 0; attempt < 8; attempt++) {
            UUID candidate = UUID.randomUUID();
            if (independentRunId(candidate, state, childExecutionId)) {
                return candidate;
            }
        }
        throw new IllegalStateException("could not assign an independent child run coordinate");
    }

    private static boolean independentRunId(
        UUID candidate,
        AgentRuntimeState state,
        UUID childExecutionId
    ) {
        if (candidate.equals(childExecutionId)) {
            return false;
        }
        AgentRuntimeCorrelationIds parent = state == null
            ? null : AgentRuntimeCorrelationIds.from(state.context());
        return parent == null
            || !candidate.equals(parent.sessionId())
            && !candidate.equals(parent.branchId())
            && !candidate.equals(parent.turnId())
            && !candidate.equals(parent.taskId())
            && !candidate.equals(parent.runId())
            && !candidate.equals(parent.executionId())
            && !candidate.equals(parent.workspaceId())
            && !candidate.equals(parent.toolCallId());
    }
}
