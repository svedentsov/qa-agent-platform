package com.svedentsov.qa.orchestration.runtime.resilience;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityBinding;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityPolicyDecision;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.capability.spi.TypedAgentRuntimeCapability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CapabilityResiliencePolicyRegistryTest {

    @Test
    void defaultMatrixBindsEveryCoreDecisionExactlyOnce() {
        CapabilityResiliencePolicyRegistry registry = registry(new CapabilityResilienceProperties());

        assertThat(registry.policyIds())
                .containsExactlyInAnyOrder(
                        java.util.Arrays.stream(AgentRuntimeDecisionType.values())
                                .map(CapabilityResiliencePolicyRegistry::coreId)
                                .toArray(String[]::new)
                );
        for (AgentRuntimeDecisionType type : AgentRuntimeDecisionType.values()) {
            CapabilityResiliencePolicy policy = registry.require(new AgentRuntimeDecision(
                    type,
                    "runtime-target",
                    Map.of(),
                    "test"
            ));
            assertThat(policy.id()).isEqualTo(CapabilityResiliencePolicyRegistry.coreId(type));
        }
    }

    @Test
    void missingAndUnknownBindingsBlockConstruction() {
        CapabilityResilienceProperties missing = new CapabilityResilienceProperties();
        Map<String, CapabilityResilienceProperties.Policy> withoutSessionSearch =
                new LinkedHashMap<>(missing.getBindings());
        withoutSessionSearch.remove("session-search");
        missing.setBindings(withoutSessionSearch);

        CapabilityResilienceProperties unknown = new CapabilityResilienceProperties();
        unknown.getBindings().put("user-controlled-capability", new CapabilityResilienceProperties.Policy());

        assertThatThrownBy(() -> registry(missing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Missing capability resilience bindings")
                .hasMessageContaining("session-search");
        assertThatThrownBy(() -> registry(unknown))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unknown capability resilience bindings")
                .hasMessageContaining("user-controlled-capability");
    }

    @Test
    void typedCapabilityRequiresExactPolicyAndRejectsDecisionFamilyFallback() {
        AgentRuntimeCapabilityRegistry capabilities = new AgentRuntimeCapabilityRegistry(List.of(typedCapability()));

        assertThatThrownBy(() -> new CapabilityResiliencePolicyRegistry(
                new CapabilityResilienceProperties(),
                capabilities
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("qa-risk-score");

        CapabilityResilienceProperties configured = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy typedPolicy = new CapabilityResilienceProperties.Policy();
        typedPolicy.setOperation(CapabilityResilienceProperties.Operation.READ);
        configured.getBindings().put("qa-risk-score", typedPolicy);
        CapabilityResiliencePolicyRegistry registry = new CapabilityResiliencePolicyRegistry(configured, capabilities);

        assertThat(registry.require(AgentRuntimeDecision.callAgent(
                "QA-RISK-SCORE",
                Map.of("requirement", "refund"),
                "test"
        )).id()).isEqualTo("qa-risk-score");
        assertThat(registry.require(new AgentRuntimeDecision(
                AgentRuntimeDecisionType.CALL_PIPELINE,
                "qa-risk-score",
                Map.of(),
                "incompatible exact target must use the actual fallback policy"
        )).id()).isEqualTo("call-pipeline");
    }

    @Test
    void internalDecisionFallbackUsesPerDecisionPoliciesAndNeedsNoUnusedExtraBinding() {
        AgentRuntimeCapabilityRegistry capabilities = new AgentRuntimeCapabilityRegistry(List.of(fallbackBinding()));

        CapabilityResiliencePolicyRegistry registry = new CapabilityResiliencePolicyRegistry(
                new CapabilityResilienceProperties(),
                capabilities
        );

        assertThat(capabilities.extensionDefinitions()).isEmpty();
        assertThat(registry.policyIds())
                .containsExactlyInAnyOrder(
                        java.util.Arrays.stream(AgentRuntimeDecisionType.values())
                                .map(CapabilityResiliencePolicyRegistry::coreId)
                                .toArray(String[]::new)
                );
    }

    @Test
    void unsafeTimeoutRetryBulkheadRateAndWriteCombinationsBlockStartup() {
        assertInvalid(properties -> properties.getBindings().get("session-search")
                .setTimeout(Duration.ofMillis(1)), "timeout");
        assertInvalid(properties -> properties.getBindings().get("session-search")
                .setMaxAttempts(6), "maxAttempts");
        assertInvalid(properties -> properties.getBindings().get("session-search")
                .setMaxConcurrentCalls(0), "maxConcurrentCalls");
        assertInvalid(properties -> properties.getBindings().get("session-search")
                .setRateLimit(0), "rateLimit");
        assertInvalid(properties -> properties.getBindings().get("session-search")
                .setRateWindow(Duration.ofMinutes(2)), "rateWindow");
        assertInvalid(properties -> {
            CapabilityResilienceProperties.Policy write = properties.getBindings().get("call-agent");
            write.setMaxAttempts(2);
            write.setIdempotencyRequirement(CapabilityResilienceProperties.IdempotencyRequirement.NOT_REQUIRED);
        }, "idempotency key or receipt");
    }

    private void assertInvalid(
            java.util.function.Consumer<CapabilityResilienceProperties> mutation,
            String expectedMessage
    ) {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        mutation.accept(properties);
        assertThatThrownBy(() -> registry(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(expectedMessage);
    }

    private CapabilityResiliencePolicyRegistry registry(CapabilityResilienceProperties properties) {
        return new CapabilityResiliencePolicyRegistry(
                properties,
                new AgentRuntimeCapabilityRegistry(List.of())
        );
    }

    private TypedAgentRuntimeCapability<String, String> typedCapability() {
        AgentCapability descriptor = new AgentCapability(
                "qa-risk-score",
                AgentCapabilityType.TOOL_AGENT,
                "Deterministic QA risk score",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of(),
                List.of("qa")
        );
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                descriptor,
                Set.of(AgentRuntimeDecisionType.CALL_AGENT),
                null
        );
        return new TypedAgentRuntimeCapability<>(
                definition,
                context -> "input",
                (input, context) -> AgentRuntimeCapabilityPolicyDecision.allow(),
                (input, context) -> Mono.just("LOW"),
                (output, context) -> new AgentRuntimeObservation(
                        definition.name(),
                        AgentRuntimeObservation.Status.SUCCESS,
                        "ok",
                        Map.of("risk", output)
                )
        );
    }

    private AgentRuntimeCapabilityBinding fallbackBinding() {
        AgentCapability descriptor = new AgentCapability(
                "runtime-built-in-dispatcher",
                AgentCapabilityType.RUNTIME_ACTION,
                "internal fallback",
                CapabilityProfile.AGENT,
                false,
                false,
                false,
                null,
                Map.of(),
                List.of("internal")
        );
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                descriptor,
                Set.of(AgentRuntimeDecisionType.values()),
                null
        );
        return new AgentRuntimeCapabilityBinding() {
            @Override
            public AgentRuntimeCapabilityDefinition definition() {
                return definition;
            }

            @Override
            public Mono<AgentRuntimeObservation> execute(
                    AgentRuntimeDecision decision,
                    com.svedentsov.qa.orchestration.runtime.AgentRuntimeState state,
                    UUID taskId
            ) {
                return Mono.just(new AgentRuntimeObservation(
                        definition.name(), AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of()));
            }

            @Override
            public boolean decisionTypeFallback() {
                return true;
            }

            @Override
            public boolean mandatoryStagesBound() {
                return true;
            }
        };
    }
}
