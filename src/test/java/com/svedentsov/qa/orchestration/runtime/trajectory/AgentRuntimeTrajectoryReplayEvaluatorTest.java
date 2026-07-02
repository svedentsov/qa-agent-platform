package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryReplayEvaluatorTest {

    private final AgentRuntimeTrajectoryReplayEvaluator evaluator = new AgentRuntimeTrajectoryReplayEvaluator();

    @Test
    void detectsMismatchedReplayArtifactsAndSensitiveValues() {
        String secret = "TOKEN_SECRET_TRAJECTORY_EVAL_20260630";
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setAssistantMessageId(UUID.randomUUID());
        trajectory.setStatus("COMPLETED");
        trajectory.setEventCount(2);
        trajectory.setFinalEvent("agent_runtime_final_answer");

        List<Map<String, Object>> trace = List.of(Map.of("event", "agent_runtime_started"));
        Map<String, Object> replay = new LinkedHashMap<>();
        replay.put("schema", "legacy-schema");
        replay.put("status", "FAILED");
        replay.put("finalEvent", "agent_runtime_failed");
        replay.put("expectedStatus", "FAILED");
        replay.put("expectedFinalEvent", "agent_runtime_failed");
        replay.put("expectedEventCount", "bad-number");
        replay.put("replayReady", false);
        replay.put("fixtureType", "successful-turn");
        replay.put("contentStored", true);
        replay.put("contextReferencesRawContentIncluded", true);
        replay.put("eventNames", List.of("agent_runtime_started"));
        replay.put("regressionAssertions", List.of());
        replay.put("debug", secret);
        replay.put("credentials", Map.of("password", "plain-password-value"));

        Map<String, Object> eval = Map.of(
                "schema", "agent-runtime-eval-summary-v1",
                "status", "COMPLETED",
                "finalEvent", "agent_runtime_final_answer",
                "eventCount", 2,
                "replayReady", true,
                "redacted", true,
                "agentVerificationEvidence", Map.of("status", "FRESH")
        );

        AgentRuntimeTrajectoryService.ReplayEvalResult result = evaluator.evaluate(trajectory, trace, replay, eval);

        assertThat(result.replayReady()).isFalse();
        assertThat(result.evalPassed()).isFalse();
        assertThat(result.failures()).hasSizeGreaterThanOrEqualTo(8);
        assertThat(result.failures())
                .anySatisfy(failure -> assertThat(failure).contains("схема фикстуры"))
                .anySatisfy(failure -> assertThat(failure).contains("количество событий трассы"))
                .anySatisfy(failure -> assertThat(failure).contains(AgentRuntimeRedactor.REDACTED));
        assertThat(result.failures().toString())
                .doesNotContain(secret)
                .doesNotContain("plain-password-value");
        assertThat(result.summary())
                .containsEntry("trajectoryStatus", "COMPLETED")
                .containsEntry("eventCount", 2)
                .containsEntry("fixtureType", "successful-turn");
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsImmutableReplayEvalResultSnapshots() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setAssistantMessageId(UUID.randomUUID());
        trajectory.setStatus("COMPLETED");
        trajectory.setEventCount(1);
        trajectory.setFinalEvent("agent_runtime_final_answer");

        Map<String, Object> nestedRedacted = new LinkedHashMap<>();
        nestedRedacted.put("status", "исходный");
        Map<String, Object> eval = new LinkedHashMap<>();
        eval.put("schema", "agent-runtime-eval-summary-v1");
        eval.put("status", "COMPLETED");
        eval.put("finalEvent", "agent_runtime_final_answer");
        eval.put("eventCount", 1);
        eval.put("replayReady", true);
        eval.put("redacted", Map.of("details", nestedRedacted));
        eval.put("agentVerificationEvidence", Map.of("status", "FRESH"));

        Map<String, Object> replay = new LinkedHashMap<>();
        replay.put("schema", "agent-runtime-trajectory-v1");
        replay.put("status", "COMPLETED");
        replay.put("finalEvent", "agent_runtime_final_answer");
        replay.put("expectedStatus", "COMPLETED");
        replay.put("expectedFinalEvent", "agent_runtime_final_answer");
        replay.put("expectedEventCount", 1);
        replay.put("replayReady", true);
        replay.put("fixtureType", "successful-turn");
        replay.put("contentStored", false);
        replay.put("contextReferencesRawContentIncluded", false);
        replay.put("eventNames", List.of("agent_runtime_final_answer"));
        replay.put("regressionAssertions", List.of("status", "eventCount"));

        AgentRuntimeTrajectoryService.ReplayEvalResult result = evaluator.evaluate(
                trajectory,
                List.of(Map.of("event", "agent_runtime_final_answer")),
                replay,
                eval
        );

        nestedRedacted.put("status", "измененный");
        Map<String, Object> redacted = (Map<String, Object>) result.summary().get("redacted");
        Map<String, Object> details = (Map<String, Object>) redacted.get("details");

        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> result.checks().add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.failures().add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.summary().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
