package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AgentCapabilityAvailabilityResolverTest {

    @Test
    void normalizesExplicitRequiredIntegrationMetadataBeforeCacheInvalidation() {
        AgentCapabilityAvailabilityResolver resolver = cachingResolver();
        AgentCapability capability = capability(
                "slack-alerts",
                Map.of("requiredIntegration", new TextAlias(" Slack "))
        );

        AgentCapability first = resolver.apply(capability, null, 0);
        AgentCapability cached = resolver.apply(capability, null, 0);
        resolver.invalidateIntegration("slack");
        AgentCapability afterInvalidation = resolver.apply(capability, null, 0);

        assertThat(first.availability().reason()).isEqualTo("call-1");
        assertThat(cached.availability().reason()).isEqualTo("call-1");
        assertThat(afterInvalidation.availability().reason()).isEqualTo("call-2");
    }

    @Test
    void normalizesPolicyExternalIntegrationsIterableBeforeCacheInvalidation() {
        AgentCapabilityAvailabilityResolver resolver = cachingResolver();
        AgentCapability capability = capability(
                "jira-sync",
                Map.of("policy", Map.of("externalIntegrations", Arrays.asList(null, " ", new TextAlias(" Jira "))))
        );

        AgentCapability first = resolver.apply(capability, null, 0);
        AgentCapability cached = resolver.apply(capability, null, 0);
        resolver.invalidateIntegration("jira");
        AgentCapability afterInvalidation = resolver.apply(capability, null, 0);

        assertThat(first.availability().reason()).isEqualTo("call-1");
        assertThat(cached.availability().reason()).isEqualTo("call-1");
        assertThat(afterInvalidation.availability().reason()).isEqualTo("call-2");
    }

    @Test
    void normalizesIntegrationCategoryMetadataBeforeCacheInvalidation() {
        AgentCapabilityAvailabilityResolver resolver = cachingResolver();
        AgentCapability capability = capability(
                "github-export",
                Map.of("category", new TextAlias(" INTEGRATIONS "))
        );

        AgentCapability first = resolver.apply(capability, null, 0);
        AgentCapability cached = resolver.apply(capability, null, 0);
        resolver.invalidateIntegration("github");
        AgentCapability afterInvalidation = resolver.apply(capability, null, 0);

        assertThat(first.availability().reason()).isEqualTo("call-1");
        assertThat(cached.availability().reason()).isEqualTo("call-1");
        assertThat(afterInvalidation.availability().reason()).isEqualTo("call-2");
    }

    private AgentCapabilityAvailabilityResolver cachingResolver() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setAvailabilityCacheTtlSeconds(60);
        AtomicInteger checks = new AtomicInteger();
        return new AgentCapabilityAvailabilityResolver(
                List.of(request -> CapabilityAvailability.unavailable("call-" + checks.incrementAndGet())),
                properties
        );
    }

    private AgentCapability capability(String name, Map<String, Object> metadata) {
        return new AgentCapability(
                name,
                AgentCapabilityType.RUNTIME_ACTION,
                "test",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                metadata,
                List.of()
        );
    }

    private record TextAlias(String value) {
        @Override
        public String toString() {
            return value;
        }
    }
}
