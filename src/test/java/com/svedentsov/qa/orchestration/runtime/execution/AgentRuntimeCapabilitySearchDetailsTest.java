package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCapabilitySearchDetailsTest {

    @Test
    void exportsSearchFiltersCountAndMatches() {
        Map<String, Object> details = new AgentRuntimeCapabilitySearchDetails(
                " release readiness ",
                "PIPELINE",
                " pipeline ",
                List.of(capability())
        ).toMap();

        assertThat(details)
                .containsEntry("query", "release readiness")
                .containsEntry("type", "PIPELINE")
                .containsEntry("tag", "pipeline")
                .containsEntry("count", 1);
        List<?> matches = (List<?>) details.get("matches");
        assertThat(matches).hasSize(1);
        Map<?, ?> match = (Map<?, ?>) matches.getFirst();
        assertThat(match.get("name")).isEqualTo("release-readiness-pipeline");
        assertThat(match.get("deferrable")).isEqualTo(true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableList(matches).add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(match).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void omitsBlankSearchFilters() {
        Map<String, Object> details = new AgentRuntimeCapabilitySearchDetails(
                " ",
                null,
                "",
                List.of()
        ).toMap();

        assertThat(details)
                .containsEntry("count", 0)
                .doesNotContainKeys("query", "type", "tag");
    }

    @Test
    void redactsSearchFiltersBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_CAPABILITY_SEARCH_20260630";

        Map<String, Object> details = new AgentRuntimeCapabilitySearchDetails(
                "query token=" + secret,
                "PIPELINE token=" + secret,
                "tag token=" + secret,
                List.of()
        ).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    private AgentCapability capability() {
        return new AgentCapability(
                "release-readiness-pipeline",
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("pipeline")
        );
    }

    @SuppressWarnings("unchecked")
    private List<Object> mutableList(Object value) {
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> mutableMap(Object value) {
        return (Map<Object, Object>) value;
    }
}
