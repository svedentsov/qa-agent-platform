package com.svedentsov.qa.orchestration.runtime.api;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryApiDtosTest {

    @Test
    void trajectorySnapshotsNestedTraceAndSummaryMapsBeforeExportingApiResponse() {
        Map<String, Object> nestedDetails = new LinkedHashMap<>();
        nestedDetails.put("status", "исходный");
        Map<String, Object> traceEvent = new LinkedHashMap<>();
        traceEvent.put("event", "agent_runtime_started");
        traceEvent.put("details", nestedDetails);
        List<Map<String, Object>> trace = new ArrayList<>();
        trace.add(traceEvent);

        Map<String, Object> replayFixtureState = new LinkedHashMap<>();
        replayFixtureState.put("ready", true);
        Map<String, Object> replayFixture = new LinkedHashMap<>();
        replayFixture.put("state", replayFixtureState);

        Map<String, Object> evalSummaryResult = new LinkedHashMap<>();
        evalSummaryResult.put("passed", true);
        Map<String, Object> evalSummary = new LinkedHashMap<>();
        evalSummary.put("result", evalSummaryResult);

        AgentRuntimeTrajectoryApiDtos.Trajectory dto = new AgentRuntimeTrajectoryApiDtos.Trajectory(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "AGENT",
                "SUCCESS",
                1,
                "agent_runtime_finished",
                false,
                "user-hash",
                "assistant-hash",
                trace,
                replayFixture,
                evalSummary,
                Instant.now()
        );

        nestedDetails.put("status", "измененный");
        trace.add(Map.of("event", "late"));
        replayFixtureState.put("ready", false);
        evalSummaryResult.put("passed", false);

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDetails = (Map<String, Object>) dto.trace().getFirst().get("details");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedReplayState = (Map<String, Object>) dto.replayFixture().get("state");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedEvalResult = (Map<String, Object>) dto.evalSummary().get("result");

        assertThat(dto.trace()).hasSize(1);
        assertThat(exportedDetails).containsEntry("status", "исходный");
        assertThat(exportedReplayState).containsEntry("ready", true);
        assertThat(exportedEvalResult).containsEntry("passed", true);
        assertThatThrownBy(() -> dto.trace().add(Map.of("event", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.trace().getFirst().put("event", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedReplayState.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedEvalResult.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void replayEvaluationSnapshotsChecksFailuresAndSummaryBeforeExportingApiResponse() {
        List<String> checks = new ArrayList<>(List.of("trace-present"));
        List<String> failures = new ArrayList<>(List.of("none"));
        Map<String, Object> nestedSummary = new LinkedHashMap<>();
        nestedSummary.put("status", "исходный");
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("details", nestedSummary);

        AgentRuntimeTrajectoryApiDtos.ReplayEvaluation dto = new AgentRuntimeTrajectoryApiDtos.ReplayEvaluation(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "SUCCESS",
                true,
                true,
                checks,
                failures,
                summary,
                Instant.now()
        );

        checks.add("late-check");
        failures.add("late-failure");
        nestedSummary.put("status", "измененный");

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedDetails = (Map<String, Object>) dto.summary().get("details");

        assertThat(dto.checks()).containsExactly("trace-present");
        assertThat(dto.failures()).containsExactly("none");
        assertThat(exportedDetails).containsEntry("status", "исходный");
        assertThatThrownBy(() -> dto.checks().add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.failures().add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> dto.summary().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
