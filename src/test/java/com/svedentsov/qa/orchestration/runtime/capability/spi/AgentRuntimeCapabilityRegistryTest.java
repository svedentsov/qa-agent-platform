package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCapabilityRegistryTest {

    @Test
    void addsAndExecutesTypedCapabilityWithoutChangingKernelDecisionTypes() {
        AgentRuntimeCapabilityRegistry registry = new AgentRuntimeCapabilityRegistry(List.of(riskCapability()));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "QA-RISK-SCORE",
                Map.of("requirement", "Refund after duplicate payment"),
                "risk analysis"
        );

        AgentRuntimeObservation observation = registry.execute(decision, null, null).orElseThrow().block();

        assertThat(observation).isNotNull();
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.details())
                .containsEntry("risk", "HIGH")
                .containsEntry("evidenceKind", "DETERMINISTIC_QA_RISK_RULE");
        assertThat(registry.definitions()).extracting(AgentRuntimeCapabilityDefinition::name)
                .containsExactly("qa-risk-score");
        assertThat(AgentRuntimeDecisionType.values()).doesNotContainNull();
    }

    @Test
    void policyDenialSkipsExecutorAndReturnsTypedFailure() {
        AgentRuntimeCapabilityRegistry registry = new AgentRuntimeCapabilityRegistry(List.of(riskCapability()));
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("qa-risk-score", Map.of(), "risk analysis");

        AgentRuntimeObservation observation = registry.execute(decision, null, null).orElseThrow().block();

        assertThat(observation).isNotNull();
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(observation.details())
                .containsEntry("failureCode", "REQUIREMENT_REQUIRED")
                .containsEntry("policyAllowed", false);
    }

    @Test
    void unsupportedDecisionTypeAndExecutorErrorFailClosedWithoutRawMessage() {
        TypedAgentRuntimeCapability<String, String> binding = riskCapability();
        AgentRuntimeObservation wrongType = binding.execute(
                AgentRuntimeDecision.callPipeline("qa-risk-score", Map.of("requirement", "x"), "wrong type"),
                null,
                null
        ).block();

        TypedAgentRuntimeCapability<String, String> broken = capability((input, context) -> Mono.error(
                new IllegalStateException("secret-token-must-not-leak")));
        AgentRuntimeObservation failed = broken.execute(
                AgentRuntimeDecision.callAgent("qa-risk-score", Map.of("requirement", "x"), "risk"),
                null,
                null
        ).block();

        assertThat(wrongType.details()).containsEntry("failureCode", "CAPABILITY_DECISION_TYPE_UNSUPPORTED");
        assertThat(failed.details()).containsEntry("failureCode", "CAPABILITY_SPI_EXECUTION_FAILED");
        assertThat(failed.summary()).doesNotContain("secret-token-must-not-leak");
    }

    @Test
    void duplicateNamesFailAtRegistryConstructionAndUnknownTargetFallsThrough() {
        assertThatThrownBy(() -> new AgentRuntimeCapabilityRegistry(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("bindings");
        TypedAgentRuntimeCapability<String, String> typed = riskCapability();
        AgentRuntimeCapabilityBinding incomplete = new AgentRuntimeCapabilityBinding() {
            @Override
            public AgentRuntimeCapabilityDefinition definition() {
                return typed.definition();
            }

            @Override
            public Mono<AgentRuntimeObservation> execute(
                    AgentRuntimeDecision decision,
                    AgentRuntimeState state,
                    UUID taskId
            ) {
                return Mono.just(new AgentRuntimeObservation(
                        "incomplete", AgentRuntimeObservation.Status.SUCCESS, "unsafe", Map.of()
                ));
            }
        };
        assertThatThrownBy(() -> new AgentRuntimeCapabilityRegistry(List.of(incomplete)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mandatory stages");
        assertThatThrownBy(() -> new AgentRuntimeCapabilityRegistry(List.of(riskCapability(), riskCapability())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("qa-risk-score");

        AgentRuntimeCapabilityRegistry registry = new AgentRuntimeCapabilityRegistry(List.of(riskCapability()));
        assertThat(registry.execute(AgentRuntimeDecision.callAgent("unknown", Map.of(), "fallback"), null, null))
                .isEmpty();
    }

    private TypedAgentRuntimeCapability<String, String> riskCapability() {
        return capability((input, context) -> Mono.just(input.toLowerCase().contains("refund") ? "HIGH" : "LOW"));
    }

    private TypedAgentRuntimeCapability<String, String> capability(
            AgentRuntimeTypedCapabilityExecutor<String, String> executor
    ) {
        AgentCapability descriptor = new AgentCapability(
                "qa-risk-score",
                AgentCapabilityType.TOOL_AGENT,
                "Deterministic QA risk score",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of("contract", Map.of(
                        "inputSchema", Map.of(
                                "type", "object",
                                "properties", Map.of("requirement", Map.of("type", "string")),
                                "required", List.of("requirement")
                        )
                )),
                List.of("qa", "risk")
        );
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                descriptor,
                Set.of(AgentRuntimeDecisionType.CALL_AGENT),
                null
        );
        return new TypedAgentRuntimeCapability<>(
                definition,
                context -> String.valueOf(context.decision().arguments().getOrDefault("requirement", "")),
                (input, context) -> input.isBlank()
                        ? AgentRuntimeCapabilityPolicyDecision.deny("REQUIREMENT_REQUIRED", "Requirement is required.")
                        : AgentRuntimeCapabilityPolicyDecision.allow(),
                executor,
                (output, context) -> new AgentRuntimeObservation(
                        definition.name(),
                        AgentRuntimeObservation.Status.SUCCESS,
                        "QA risk score calculated.",
                        Map.of("risk", output, "evidenceKind", "DETERMINISTIC_QA_RISK_RULE")
                )
        );
    }
}
