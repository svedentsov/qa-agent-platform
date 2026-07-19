package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class TypedAgentRuntimeCapability<I, O> implements AgentRuntimeCapabilityBinding {
    private final AgentRuntimeCapabilityDefinition definition;
    private final AgentRuntimeCapabilityInputBinder<I> binder;
    private final AgentRuntimeCapabilityPolicy<I> policy;
    private final AgentRuntimeTypedCapabilityExecutor<I, O> executor;
    private final AgentRuntimeCapabilityEvidenceMapper<O> evidenceMapper;

    public TypedAgentRuntimeCapability(
            AgentRuntimeCapabilityDefinition definition,
            AgentRuntimeCapabilityInputBinder<I> binder,
            AgentRuntimeCapabilityPolicy<I> policy,
            AgentRuntimeTypedCapabilityExecutor<I, O> executor,
            AgentRuntimeCapabilityEvidenceMapper<O> evidenceMapper
    ) {
        this.definition = Objects.requireNonNull(definition, "definition");
        this.binder = Objects.requireNonNull(binder, "binder");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.evidenceMapper = Objects.requireNonNull(evidenceMapper, "evidenceMapper");
    }

    @Override
    public AgentRuntimeCapabilityDefinition definition() {
        return definition;
    }

    @Override
    public boolean mandatoryStagesBound() {
        return true;
    }

    @Override
    public Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        AgentRuntimeCapabilityExecutionContext context = new AgentRuntimeCapabilityExecutionContext(decision, state, taskId);
        if (decision == null || decision.type() == null || !definition.acceptedDecisionTypes().contains(decision.type())) {
            return Mono.just(failure("CAPABILITY_DECISION_TYPE_UNSUPPORTED"));
        }
        return Mono.defer(() -> {
                    I input = Objects.requireNonNull(binder.bind(context), "Capability binder returned null");
                    AgentRuntimeCapabilityPolicyDecision policyDecision = Objects.requireNonNull(
                            policy.evaluate(input, context), "Capability policy returned null");
                    if (!policyDecision.allowed()) {
                        return Mono.just(new AgentRuntimeObservation(
                                definition.name(), AgentRuntimeObservation.Status.FAILURE, policyDecision.summary(),
                                Map.of("failureCode", policyDecision.code(), "policyAllowed", false)));
                    }
                    return Objects.requireNonNull(executor.execute(input, context), "Capability executor returned null")
                            .map(output -> Objects.requireNonNull(
                                    evidenceMapper.toObservation(output, context), "Capability evidence mapper returned null"));
                })
                .onErrorResume(error -> Mono.deferContextual(reactorContext ->
                        Boolean.TRUE.equals(reactorContext.getOrDefault(
                                AgentRuntimeCapabilityBinding.RESILIENCE_MANAGED_CONTEXT_KEY,
                                Boolean.FALSE
                        ))
                                ? Mono.error(error)
                                : Mono.just(failure("CAPABILITY_SPI_EXECUTION_FAILED"))));
    }

    private AgentRuntimeObservation failure(String code) {
        return new AgentRuntimeObservation(
                definition.name(), AgentRuntimeObservation.Status.FAILURE,
                "Capability execution failed at the typed SPI boundary.", Map.of("failureCode", code));
    }
}
