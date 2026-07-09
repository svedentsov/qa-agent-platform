package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCapabilityCatalogExecutorTest {

    private final AgentRuntimeCapabilityCatalogExecutor executor = new AgentRuntimeCapabilityCatalogExecutor();

    @Test
    void searchFindsDeferrableCapabilityByQueryTypeAndTag() {
        AgentRuntimeState state = state(new AgentCapabilityCatalog(
                7,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(capability("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, false, "agent")),
                List.of(capability("release-readiness-pipeline", AgentCapabilityType.PIPELINE, true, "pipeline", "release"))
        ));

        AgentRuntimeObservation observation = executor.search(
                AgentRuntimeDecision.capabilitySearch(Map.of(
                        "query", "release readiness",
                        "type", "pipeline",
                        "tag", "release"
                ), "discover release pipeline"),
                state
        );

        assertThat(observation.capabilityName()).isEqualTo("CAPABILITY_SEARCH");
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.details()).containsEntry("count", 1);
        assertThat(matches(observation)).singleElement()
                .satisfies(match -> assertThat(match)
                        .containsEntry("name", "release-readiness-pipeline")
                        .containsEntry("type", AgentCapabilityType.PIPELINE.name())
                        .containsEntry("deferrable", true)
                        .containsEntry("available", true));
    }

    @Test
    void describeReturnsScopedWorkerOnlyDenialForNormalChatProfile() {
        AgentRuntimeState state = state(new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(),
                List.of()
        ));

        AgentRuntimeObservation observation = executor.describe(
                AgentRuntimeDecision.capabilityDescribe("TASK_BOARD_COMPLETE", "inspect worker action"),
                state
        );

        assertThat(observation.capabilityName()).isEqualTo("CAPABILITY_DESCRIBE");
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
        assertThat(observation.details())
                .containsEntry("requestedCapability", "TASK_BOARD_COMPLETE")
                .containsEntry("scopeDenied", true)
                .containsEntry("workerOnly", true)
                .containsEntry("hiddenFromNormalChat", true)
                .containsEntry("requiredCapabilityProfile", CapabilityProfile.TASK_WORKER.name())
                .containsEntry("currentCapabilityProfile", CapabilityProfile.AGENT.name());
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> matches(AgentRuntimeObservation observation) {
        return (List<Map<String, Object>>) observation.details().get("matches");
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog) {
        return new AgentRuntimeState(null, null, catalog, List.of(), 0);
    }

    private AgentCapability capability(
            String name,
            AgentCapabilityType type,
            boolean deferrable,
            String... tags
    ) {
        return new AgentCapability(
                name,
                type,
                "Capability " + name,
                CapabilityProfile.AGENT,
                !deferrable,
                deferrable,
                false,
                CapabilityAvailability.available(),
                Map.of("source", "test"),
                List.of(tags)
        );
    }
}
