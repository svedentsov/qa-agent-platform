package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCapabilityDetailsTest {

    @Test
    void exportsSearchMatchWithoutDescriptionOnlyFields() {
        Map<String, Object> details = AgentRuntimeCapabilityDetails.searchMatch(capability()).toMap();

        assertThat(details)
                .containsEntry("name", "release-readiness-pipeline")
                .containsEntry("type", AgentCapabilityType.PIPELINE.name())
                .containsEntry("description", "Pipeline")
                .containsEntry("requiresApproval", true)
                .containsEntry("available", false)
                .containsEntry("coreVisible", false)
                .containsEntry("deferrable", true)
                .containsEntry("tags", List.of("pipeline", "release"))
                .doesNotContainKey("availabilityStatus")
                .doesNotContainKey("metadata");
    }

    @Test
    void exportsDescriptionFields() {
        Map<String, Object> details = AgentRuntimeCapabilityDetails.description(capability()).toMap();

        assertThat(details)
                .containsEntry("availabilityStatus", "REQUIRES_CONFIGURATION")
                .containsEntry("availabilityReason", "missing token")
                .containsEntry("requiredIntegration", "ci")
                .containsEntry("metadata", Map.of("owner", "qa"));
    }

    @Test
    void redactsCapabilityTextMetadataAndTagsBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_CAPABILITY_DETAILS_20260630";
        AgentCapability capability = new AgentCapability(
                "release token=" + secret,
                AgentCapabilityType.PIPELINE,
                "Pipeline token=" + secret,
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.requiresConfiguration("ci token=" + secret, "missing token=" + secret),
                Map.of("apiKey", secret, "owner", "qa token=" + secret),
                List.of("pipeline", "tag token=" + secret)
        );

        Map<String, Object> details = AgentRuntimeCapabilityDetails.description(capability).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("type", AgentCapabilityType.PIPELINE.name())
                .containsEntry("requiresApproval", true)
                .containsEntry("deferrable", true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedCapabilityMetadataAndExportsImmutableDetails() {
        Map<String, Object> routing = new LinkedHashMap<>();
        routing.put("owner", "qa");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("routing", routing);

        AgentCapability capability = new AgentCapability(
                "release-readiness-pipeline",
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.available(),
                metadata,
                List.of("pipeline")
        );
        Map<String, Object> details = AgentRuntimeCapabilityDetails.description(capability).toMap();
        routing.put("owner", "dev");

        Map<String, Object> exportedMetadata = (Map<String, Object>) details.get("metadata");
        Map<String, Object> exportedRouting = (Map<String, Object>) exportedMetadata.get("routing");

        assertThat(exportedRouting).containsEntry("owner", "qa");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedRouting.put("owner", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentCapability capability() {
        return new AgentCapability(
                "release-readiness-pipeline",
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.requiresConfiguration("ci", "missing token"),
                Map.of("owner", "qa"),
                List.of("pipeline", "release")
        );
    }
}
