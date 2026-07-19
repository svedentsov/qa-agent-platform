package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityBinding;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityPolicyDecision;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.capability.spi.TypedAgentRuntimeCapability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCapabilityDispatcherTest {

    @Test
    void injectedTargetBindingWinsAndUnknownTargetUsesBuiltInDispatcher() {
        RuntimeCapabilityExecutor builtIn = (decision, state, taskId) -> Mono.just(observation("built-in"));
        AgentRuntimeCapabilityDispatcher dispatcher = new AgentRuntimeCapabilityDispatcher(
                new AgentRuntimeCapabilityRegistry(List.of(
                        extension(),
                        fallback(builtIn)
                ))
        );

        AgentRuntimeObservation extension = dispatcher.dispatch(
                AgentRuntimeDecision.callAgent("qa-extension", Map.of(), "extension"), null, null)
                .orElseThrow().block();
        AgentRuntimeObservation fallback = dispatcher.dispatch(
                AgentRuntimeDecision.callAgent("ordinary-agent", Map.of(), "built-in"), null, null)
                .orElseThrow().block();
        AgentRuntimeObservation description = dispatcher.dispatch(
                AgentRuntimeDecision.capabilityDescribe("qa-extension", "describe"), null, null)
                .orElseThrow().block();

        assertThat(extension.capabilityName()).isEqualTo("extension");
        assertThat(fallback.capabilityName()).isEqualTo("built-in");
        assertThat(description.capabilityName()).isEqualTo("built-in");
    }

    @Test
    void unsupportedDecisionHasNoImplicitExecutor() {
        AgentRuntimeCapabilityDispatcher dispatcher = new AgentRuntimeCapabilityDispatcher(
                new AgentRuntimeCapabilityRegistry(List.of())
        );
        assertThat(dispatcher.dispatch(AgentRuntimeDecision.finalAnswer("answer"), null, null)).isEmpty();
    }

    private TypedAgentRuntimeCapability<String, String> extension() {
        AgentCapability capability = new AgentCapability(
                "qa-extension", AgentCapabilityType.TOOL_AGENT, "test", CapabilityProfile.AGENT,
                true, false, false, null, Map.of(), List.of());
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                capability, Set.of(AgentRuntimeDecisionType.CALL_AGENT), null);
        return new TypedAgentRuntimeCapability<>(
                definition,
                context -> "input",
                (input, context) -> AgentRuntimeCapabilityPolicyDecision.allow(),
                (input, context) -> Mono.just("output"),
                (output, context) -> observation("extension")
        );
    }

    private AgentRuntimeCapabilityBinding fallback(RuntimeCapabilityExecutor executor) {
        AgentCapability capability = new AgentCapability(
                "test-built-in-fallback", AgentCapabilityType.RUNTIME_ACTION, "test", CapabilityProfile.AGENT,
                false, false, false, null, Map.of(), List.of());
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                capability,
                Set.of(AgentRuntimeDecisionType.CALL_AGENT, AgentRuntimeDecisionType.CAPABILITY_DESCRIBE),
                null
        );
        return new AgentRuntimeCapabilityBinding() {
            @Override
            public AgentRuntimeCapabilityDefinition definition() {
                return definition;
            }

            @Override
            public boolean decisionTypeFallback() {
                return true;
            }

            @Override
            public boolean mandatoryStagesBound() {
                return true;
            }

            @Override
            public Mono<AgentRuntimeObservation> execute(
                    AgentRuntimeDecision decision,
                    AgentRuntimeState state,
                    UUID taskId
            ) {
                return executor.execute(decision, state, taskId);
            }
        };
    }

    private AgentRuntimeObservation observation(String name) {
        return new AgentRuntimeObservation(name, AgentRuntimeObservation.Status.SUCCESS, name, Map.of());
    }
}
