package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CapabilityNullableMapContractsTest {

    @Test
    void availabilityPreservesNullableJsonMetadata() {
        CapabilityAvailability availability = new CapabilityAvailability(
                CapabilityAvailabilityStatus.AVAILABLE,
                null,
                null,
                Instant.parse("2026-06-29T10:00:00Z"),
                mapWithNull("integrationHint")
        );

        assertThat(availability.metadata()).containsEntry("integrationHint", null);
        assertThatThrownBy(() -> availability.metadata().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void availabilitySnapshotsNestedMetadataAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("details", nested);

        CapabilityAvailability availability = new CapabilityAvailability(
                CapabilityAvailabilityStatus.AVAILABLE,
                null,
                null,
                Instant.parse("2026-06-29T10:00:00Z"),
                metadata
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) availability.metadata().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void requestPreservesNullableJsonContext() {
        CapabilityAvailabilityRequest request = new CapabilityAvailabilityRequest(
                " test-case-generator ",
                CapabilityProfile.AGENT,
                null,
                mapWithNull("sessionId")
        );

        assertThat(request.context()).containsEntry("sessionId", null);
        assertThatThrownBy(() -> request.context().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void catalogTraceSummaryPreservesNullableToolsetSnapshot() {
        AgentCapabilityCatalogTraceSummary summary = new AgentCapabilityCatalogTraceSummary(
                3,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-29T10:00:00Z"),
                2,
                1,
                "fingerprint",
                mapWithNull("toolsetPolicy")
        );

        Map<?, ?> snapshot = (Map<?, ?>) summary.toMap().get("toolsetSnapshot");

        assertThat(snapshot.get("toolsetPolicy")).isNull();
        assertThatThrownBy(() -> summary.toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> mutableMap(snapshot).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> summary.toolsetSnapshot().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<Object, Object> mutableMap(Map<?, ?> map) {
        return (Map) map;
    }

    private static Map<String, Object> mapWithNull(String key) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(key, null);
        return map;
    }
}
