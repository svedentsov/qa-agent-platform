package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeResultTest {

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsTraceDeeplyAndReturnsImmutableTrace() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "before");
        details.put("steps", new ArrayList<>(List.of("planned")));
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "agent_runtime_observation");
        event.put("details", details);
        List<Map<String, Object>> trace = new ArrayList<>(List.of(event));

        AgentRuntimeResult result = new AgentRuntimeResult(" done ", false, null, trace,
        null,
        java.util.List.of());

        details.put("status", "after");
        ((List<String>) details.get("steps")).add("mutated");
        event.put("event", "mutation");
        trace.add(Map.of("event", "late"));

        Map<String, Object> copiedEvent = result.trace().getFirst();
        Map<String, Object> copiedDetails = (Map<String, Object>) copiedEvent.get("details");
        List<String> copiedSteps = (List<String>) copiedDetails.get("steps");

        assertThat(result.finalAnswer()).isEqualTo("done");
        assertThat(result.status()).isEqualTo(AgentRuntimeStatus.COMPLETED);
        assertThat(result.completed()).isTrue();
        assertThat(result.observations()).isEmpty();
        assertThat(result.trace()).hasSize(1);
        assertThat(copiedEvent).containsEntry("event", "agent_runtime_observation");
        assertThat(copiedDetails).containsEntry("status", "before");
        assertThat(copiedSteps).containsExactly("planned");

        assertThatThrownBy(() -> result.trace().add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedEvent.put("event", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedDetails.put("status", "late"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedSteps.add("late"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nonSuccessfulStatusCannotBecomeCompletedBecauseItHasAnswerText() {
        AgentRuntimeResult timeout = new AgentRuntimeResult(
                "Timeout has a user-facing explanation.",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.TIMEOUT,
                java.util.List.of()
        );

        assertThat(timeout.incomplete()).isTrue();
        assertThat(timeout.completed()).isFalse();
        assertThat(timeout.status()).isEqualTo(AgentRuntimeStatus.TIMEOUT);
    }

    @Test
    void emptySuccessfulAnswerIsNormalizedToIncomplete() {
        AgentRuntimeResult result = new AgentRuntimeResult(
                " ",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.COMPLETED,
                java.util.List.of()
        );

        assertThat(result.status()).isEqualTo(AgentRuntimeStatus.INCOMPLETE);
        assertThat(result.completed()).isFalse();
    }

    @Test
    void carriesAnImmutableOrderedUsedEvidenceManifestWithBackwardCompatibleDefaults() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        AgentRuntimeResult grounded = new AgentRuntimeResult(
                "grounded",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.COMPLETED,
                List.of(first, second)
        );
        AgentRuntimeResult legacy = new AgentRuntimeResult(
                "legacy",
                false,
                List.of(),
                List.of(),
                AgentRuntimeStatus.COMPLETED,
                java.util.List.of()
        );

        assertThat(grounded.usedEvidenceIds()).containsExactly(first, second);
        assertThatThrownBy(() -> grounded.usedEvidenceIds().add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(legacy.usedEvidenceIds()).isEmpty();
    }
}
