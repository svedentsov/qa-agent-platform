package com.svedentsov.qa.orchestration.runtime.resilience;

import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CapabilityResilienceStartupContextTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void validDefaultMatrixCreatesMandatoryMiddleware() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(CapabilityResiliencePolicyRegistry.class);
            assertThat(context).hasSingleBean(AgentRuntimeCapabilityResilienceMiddleware.class);
        });
    }

    @Test
    void oneBoundOverrideKeepsTheCompleteDefaultMatrix() {
        contextRunner
                .withPropertyValues(
                        "app.agent-runtime.resilience.bindings.session-search.timeout=20s"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CapabilityResiliencePolicyRegistry registry = context.getBean(
                            CapabilityResiliencePolicyRegistry.class
                    );
                    assertThat(registry.require(com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision
                                    .sessionSearch(java.util.Map.of(), "test")).timeout())
                            .isEqualTo(java.time.Duration.ofSeconds(20));
                    assertThat(registry.policyIds()).hasSize(17);
                });
    }

    @Test
    void unsafeBoundValueFailsApplicationStartup() {
        contextRunner
                .withPropertyValues(
                        "app.agent-runtime.resilience.bindings.session-search.timeout=1ms"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void unknownConfiguredCapabilityFailsApplicationStartup() {
        contextRunner
                .withPropertyValues(
                        "app.agent-runtime.resilience.bindings.unknown-runtime.operation=read"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CapabilityResilienceProperties.class)
    static class TestConfiguration {
        @Bean
        AgentRuntimeCapabilityRegistry capabilityRegistry() {
            return new AgentRuntimeCapabilityRegistry(List.of());
        }

        @Bean
        CapabilityResiliencePolicyRegistry resiliencePolicyRegistry(
                CapabilityResilienceProperties properties,
                AgentRuntimeCapabilityRegistry capabilityRegistry
        ) {
            return new CapabilityResiliencePolicyRegistry(properties, capabilityRegistry);
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        AgentRuntimeCapabilityResilienceMiddleware resilienceMiddleware(
                CapabilityResiliencePolicyRegistry policies,
                Clock clock,
                MeterRegistry meters
        ) {
            return new AgentRuntimeCapabilityResilienceMiddleware(policies, clock, meters);
        }
    }
}
