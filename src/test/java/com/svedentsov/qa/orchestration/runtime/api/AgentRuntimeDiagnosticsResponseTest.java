package com.svedentsov.qa.orchestration.runtime.api;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDiagnosticsResponseTest {

    @Test
    void stabilitySnapshotsNestedDiagnosticsMapsBeforeExportingApiResponse() {
        Map<String, Object> boundaryReason = new LinkedHashMap<>();
        boundaryReason.put("status", "исходный");
        Map<String, Object> projectInstructionBoundary = new LinkedHashMap<>();
        projectInstructionBoundary.put("reason", boundaryReason);

        Map<String, Object> lifecycleEvent = new LinkedHashMap<>();
        lifecycleEvent.put("status", "RUNNING");
        Map<String, Object> sessionLifecycle = new LinkedHashMap<>();
        sessionLifecycle.put("events", List.of(lifecycleEvent));

        AgentRuntimeDiagnosticsResponse.AgentRuntimeStability stability =
                new AgentRuntimeDiagnosticsResponse.AgentRuntimeStability(
                        true,
                        true,
                        true,
                        "FIFO_WITH_CONTROL_BYPASS_BASE",
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        projectInstructionBoundary,
                        sessionLifecycle
                );

        boundaryReason.put("status", "измененный");
        lifecycleEvent.put("status", "FAILED");

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedReason =
                (Map<String, Object>) stability.projectInstructionBoundary().get("reason");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> exportedEvents =
                (List<Map<String, Object>>) stability.sessionLifecycle().get("events");

        assertThat(exportedReason).containsEntry("status", "исходный");
        assertThat(exportedEvents.getFirst()).containsEntry("status", "RUNNING");
        assertThatThrownBy(() -> stability.projectInstructionBoundary().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedReason.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvents.add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvents.getFirst().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void runtimeModeSnapshotsNestedPolicyMapBeforeExportingApiResponse() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("allowWriteScopes", false);
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("capabilities", nested);

        AgentRuntimeDiagnosticsResponse.AgentRuntimeModeDiagnostics runtimeMode =
                new AgentRuntimeDiagnosticsResponse.AgentRuntimeModeDiagnostics(
                        "",
                        "ARCHITECT_PLAN",
                        "Architect Plan",
                        "AGENT",
                        "USER_REQUEST",
                        "mode_123",
                        "",
                        "",
                        false,
                        policy
                );

        nested.put("allowWriteScopes", true);

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedCapabilities =
                (Map<String, Object>) runtimeMode.policy().get("capabilities");

        assertThat(exportedCapabilities).containsEntry("allowWriteScopes", false);
        assertThatThrownBy(() -> runtimeMode.policy().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedCapabilities.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
