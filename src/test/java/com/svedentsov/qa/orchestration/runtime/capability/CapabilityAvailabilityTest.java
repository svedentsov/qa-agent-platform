package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CapabilityAvailabilityTest {

    @Test
    void helperFactoriesNormalizeAvailabilityStates() {
        assertThat(CapabilityAvailability.available().isAvailable()).isTrue();
        assertThat(CapabilityAvailability.unavailable(" disabled ").status())
                .isEqualTo(CapabilityAvailabilityStatus.UNAVAILABLE);
        assertThat(CapabilityAvailability.requiresConfiguration("jira", "missing token").requiredIntegration())
                .isEqualTo("jira");
        assertThat(CapabilityAvailability.forbidden("out of scope").status())
                .isEqualTo(CapabilityAvailabilityStatus.FORBIDDEN);
    }

    @Test
    void requestRequiresCapabilityNameAndDefaultsProfile() {
        assertThatThrownBy(() -> new CapabilityAvailabilityRequest(" ", null, null, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Нужно указать имя возможности");

        CapabilityAvailabilityRequest request = new CapabilityAvailabilityRequest(" test-case-generator ", null, null, null);

        assertThat(request.capabilityName()).isEqualTo("test-case-generator");
        assertThat(request.capabilityProfile()).isEqualTo(CapabilityProfile.CHAT);
        assertThat(request.context()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void requestSnapshotsNestedContextAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("details", nested);

        CapabilityAvailabilityRequest request = new CapabilityAvailabilityRequest(
                " test-case-generator ",
                null,
                null,
                context
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) request.context().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> request.context().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
