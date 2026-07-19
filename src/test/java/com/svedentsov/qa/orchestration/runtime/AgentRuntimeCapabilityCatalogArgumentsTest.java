package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeCapabilityCatalogArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCapabilityCatalogArgumentsTest {

    @Test
    void normalizesPrimaryCatalogSearchArguments() {
        AgentRuntimeCapabilityCatalogArguments arguments = AgentRuntimeCapabilityCatalogArguments.from(
                AgentRuntimeDecision.capabilitySearch(Map.of(
                        "query", "  release readiness  ",
                        "type", " pipeline ",
                        "tag", " ci ",
                        "domain", " delivery ",
                        "scope", " project ",
                        "limit", 50
                ), "discover")
        );

        assertThat(arguments.query()).isEqualTo("release readiness");
        assertThat(arguments.type()).isEqualTo("pipeline");
        assertThat(arguments.tag()).isEqualTo("ci");
        assertThat(arguments.domain()).isEqualTo("delivery");
        assertThat(arguments.scope()).isEqualTo("project");
        assertThat(arguments.limit()).isEqualTo(10);
    }

    @Test
    void normalizesLegacyCatalogSearchAliases() {
        AgentRuntimeCapabilityCatalogArguments arguments = AgentRuntimeCapabilityCatalogArguments.from(
                AgentRuntimeDecision.capabilitySearch(Map.of(
                        "q", "root cause",
                        "capabilityType", "system_agent",
                        "category", "analysis"
                ), "discover")
        );

        assertThat(arguments.query()).isEqualTo("root cause");
        assertThat(arguments.type()).isEqualTo("system_agent");
        assertThat(arguments.tag()).isEqualTo("analysis");
        assertThat(arguments.limit()).isEqualTo(10);
    }

    @Test
    void keepsEmptyValuesForMissingArguments() {
        AgentRuntimeCapabilityCatalogArguments arguments = AgentRuntimeCapabilityCatalogArguments.from(null);

        assertThat(arguments.query()).isEmpty();
        assertThat(arguments.type()).isEmpty();
        assertThat(arguments.tag()).isEmpty();
        assertThat(arguments.domain()).isEmpty();
        assertThat(arguments.scope()).isEmpty();
        assertThat(arguments.limit()).isEqualTo(10);
    }
}
