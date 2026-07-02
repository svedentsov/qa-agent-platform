package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryReplayEvaluationSummaryTest {

    @Test
    void keepsReplayEvaluationSummaryShapeAndImmutableMapContract() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setStatus("RECOVERABLE_FAILURE");
        trajectory.setEventCount(3);
        trajectory.setFinalEvent("runtime_recoverable_checkpoint");
        trajectory.setContainsError(true);
        trajectory.setTraceJson(Json.of("[]"));
        trajectory.setReplayFixtureJson(Json.of("{}"));
        trajectory.setEvalSummaryJson(Json.of("{}"));

        Map<String, Object> replay = new LinkedHashMap<>();
        replay.put("fixtureType", "recoverable-failure-turn");
        replay.put("contentStored", false);
        replay.put("contextReferenceSetHash", "replay-hash");
        replay.put("contextReferenceCount", 4);

        Map<String, Object> eval = new LinkedHashMap<>();
        eval.put("contextReferenceSetHash", "eval-hash");
        eval.put("contextReferenceCount", 5);
        eval.put("evidenceFreshnessStatus", "FRESH");
        eval.put("evidenceStaleReason", "");
        eval.put("redacted", true);

        Map<String, Object> summary = AgentRuntimeTrajectoryReplayEvaluationSummary
                .from(trajectory, replay, eval)
                .toMap();

        assertThat(new ArrayList<>(summary.keySet())).containsExactly(
                "trajectoryStatus",
                "fixtureType",
                "eventCount",
                "finalEvent",
                "containsError",
                "contentStored",
                "contextReferenceSetHash",
                "contextReferenceCount",
                "evidenceFreshnessStatus",
                "evidenceStaleReason",
                "redacted"
        );
        assertThat(summary)
                .containsEntry("trajectoryStatus", "RECOVERABLE_FAILURE")
                .containsEntry("fixtureType", "recoverable-failure-turn")
                .containsEntry("eventCount", 3)
                .containsEntry("finalEvent", "runtime_recoverable_checkpoint")
                .containsEntry("containsError", true)
                .containsEntry("contentStored", false)
                .containsEntry("contextReferenceSetHash", "eval-hash")
                .containsEntry("contextReferenceCount", 5)
                .containsEntry("evidenceFreshnessStatus", "FRESH")
                .containsEntry("evidenceStaleReason", "")
                .containsEntry("redacted", true);
        assertThatThrownBy(() -> summary.put("extra", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void fallsBackToReplayContextReferenceValuesWhenEvalDoesNotCarryThem() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setStatus("COMPLETED");
        trajectory.setEventCount(1);
        trajectory.setFinalEvent("agent_runtime_final_answer");

        Map<String, Object> summary = AgentRuntimeTrajectoryReplayEvaluationSummary
                .from(
                        trajectory,
                        Map.of(
                                "fixtureType", "successful-turn",
                                "contentStored", false,
                                "contextReferenceSetHash", "replay-only-hash",
                                "contextReferenceCount", 2
                        ),
                        Map.of(
                                "evidenceFreshnessStatus", "NOT_RUN",
                                "redacted", true
                        )
                )
                .toMap();

        assertThat(summary)
                .containsEntry("contextReferenceSetHash", "replay-only-hash")
                .containsEntry("contextReferenceCount", 2);
        assertThat(new ArrayList<>(summary.keySet())).hasSameElementsAs(List.of(
                "trajectoryStatus",
                "fixtureType",
                "eventCount",
                "finalEvent",
                "containsError",
                "contentStored",
                "contextReferenceSetHash",
                "contextReferenceCount",
                "evidenceFreshnessStatus",
                "evidenceStaleReason",
                "redacted"
        ));
    }

    @Test
    void redactsReplayEvaluationSummaryBeforeExportingMap() {
        String secret = "TOKEN_SECRET_TRAJECTORY_REPLAY_EVAL_SUMMARY_20260630";
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setStatus("FAILED token=" + secret);
        trajectory.setEventCount(3);
        trajectory.setFinalEvent("agent_runtime_failed token=" + secret);
        trajectory.setContainsError(true);

        Map<String, Object> summary = AgentRuntimeTrajectoryReplayEvaluationSummary
                .from(
                        trajectory,
                        Map.of(
                                "fixtureType", "failed-turn token=" + secret,
                                "contentStored", false,
                                "contextReferenceSetHash", "replay-hash-" + secret,
                                "contextReferenceCount", 2
                        ),
                        Map.of(
                                "contextReferenceSetHash", "eval-hash-" + secret,
                                "evidenceFreshnessStatus", "STALE token=" + secret,
                                "evidenceStaleReason", "reason token=" + secret,
                                "redacted", true
                        )
                )
                .toMap();

        assertThat(summary.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedReplayEvalObjectsAndExportsDeepImmutableSummary() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setStatus("COMPLETED");
        trajectory.setEventCount(1);
        trajectory.setFinalEvent("agent_runtime_final_answer");
        Map<String, Object> nestedRedaction = new LinkedHashMap<>();
        nestedRedaction.put("status", "исходный");
        Map<String, Object> redacted = new LinkedHashMap<>();
        redacted.put("details", nestedRedaction);

        Map<String, Object> summary = AgentRuntimeTrajectoryReplayEvaluationSummary
                .from(
                        trajectory,
                        Map.of("fixtureType", "successful-turn", "contentStored", false),
                        Map.of("redacted", redacted)
                )
                .toMap();

        nestedRedaction.put("status", "измененный");
        Map<String, Object> exportedRedacted = (Map<String, Object>) summary.get("redacted");
        Map<String, Object> exportedDetails = (Map<String, Object>) exportedRedacted.get("details");
        assertThat(exportedDetails).containsEntry("status", "исходный");
        assertThatThrownBy(() -> exportedDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
