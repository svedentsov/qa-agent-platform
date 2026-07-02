package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryReplayFixtureTest {

    @Test
    void keepsReplayFixtureJsonShapeAndImmutableMapContract() {
        Map<String, Object> fixture = new AgentRuntimeTrajectoryReplayFixture(
                "successful-turn",
                true,
                "session-1",
                "user-message-1",
                "assistant-message-1",
                "task-1",
                "AGENT",
                "COMPLETED",
                "COMPLETED",
                List.of("agent_runtime_started", "agent_runtime_final_answer"),
                "agent_runtime_final_answer",
                "agent_runtime_final_answer",
                2,
                Map.of("containsError", false),
                List.of(Map.of("type", "status", "expected", "COMPLETED")),
                "user-hash",
                "assistant-hash",
                10,
                20,
                false,
                Map.of("referenceCount", 1),
                "set-hash",
                1,
                false,
                Map.of("status", "FRESH"),
                "сырые промпты, контент, ответы, токены и секреты скрыты"
        ).toMap();

        assertThat(new ArrayList<>(fixture.keySet())).containsExactly(
                "schema",
                "fixtureType",
                "replayReady",
                "sessionId",
                "userMessageId",
                "assistantMessageId",
                "taskId",
                "interactionMode",
                "status",
                "expectedStatus",
                "eventNames",
                "finalEvent",
                "expectedFinalEvent",
                "expectedEventCount",
                "failureSignals",
                "regressionAssertions",
                "userContentHash",
                "assistantContentHash",
                "userContentLength",
                "assistantContentLength",
                "contentStored",
                "contextReferences",
                "contextReferenceSetHash",
                "contextReferenceCount",
                "contextReferencesRawContentIncluded",
                "agentVerificationEvidence",
                "redaction"
        );
        assertThat(fixture)
                .containsEntry("schema", "agent-runtime-trajectory-v1")
                .containsEntry("fixtureType", "successful-turn")
                .containsEntry("contentStored", false)
                .containsEntry("contextReferencesRawContentIncluded", false);
        assertThatThrownBy(() -> fixture.put("extra", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsReplayFixtureScalarNestedMapsAndAssertionsBeforeExportingMap() {
        String secret = "TOKEN_SECRET_TRAJECTORY_REPLAY_FIXTURE_20260630";

        Map<String, Object> fixture = new AgentRuntimeTrajectoryReplayFixture(
                "failed-turn token=" + secret,
                false,
                "session-" + secret,
                "user-message-" + secret,
                "assistant-message-" + secret,
                "task-" + secret,
                "AGENT token=" + secret,
                "FAILED token=" + secret,
                "FAILED token=" + secret,
                List.of("agent_runtime_started", "agent_runtime_failed token=" + secret),
                "agent_runtime_failed token=" + secret,
                "agent_runtime_failed token=" + secret,
                2,
                Map.of("reason", "failed token=" + secret, "authorization", "Bearer raw-authorization"),
                List.of(Map.of(
                        "type", "status token=" + secret,
                        "expected", Map.of("token", secret, "status", "FAILED token=" + secret)
                )),
                "user-hash-" + secret,
                "assistant-hash-" + secret,
                10,
                20,
                false,
                Map.of("sourceUri", "file:///tmp/context?token=" + secret, "secret", "raw-secret-value"),
                "set-hash-" + secret,
                1,
                false,
                Map.of("status", "STALE token=" + secret, "verificationHash", "hash-" + secret),
                "redaction note token=" + secret
        ).toMap();

        assertThat(fixture.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret)
                .doesNotContain("raw-authorization")
                .doesNotContain("raw-secret-value");
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedReplayFixtureMapsAndExportsDeepImmutableMap() {
        Map<String, Object> nestedSignal = new LinkedHashMap<>();
        nestedSignal.put("status", "сигнал исходный");
        Map<String, Object> failureSignals = new LinkedHashMap<>();
        failureSignals.put("details", nestedSignal);
        Map<String, Object> nestedAssertion = new LinkedHashMap<>();
        nestedAssertion.put("status", "проверка исходная");
        Map<String, Object> assertion = new LinkedHashMap<>();
        assertion.put("type", "status");
        assertion.put("expected", nestedAssertion);

        Map<String, Object> fixture = new AgentRuntimeTrajectoryReplayFixture(
                "successful-turn",
                true,
                "session-1",
                "user-message-1",
                "assistant-message-1",
                "task-1",
                "AGENT",
                "COMPLETED",
                "COMPLETED",
                List.of("agent_runtime_started"),
                "agent_runtime_final_answer",
                "agent_runtime_final_answer",
                1,
                failureSignals,
                List.of(assertion),
                "user-hash",
                "assistant-hash",
                10,
                20,
                false,
                Map.of("referenceCount", 1),
                "set-hash",
                1,
                false,
                Map.of("status", "FRESH"),
                "redacted"
        ).toMap();

        nestedSignal.put("status", "сигнал измененный");
        nestedAssertion.put("status", "проверка измененная");
        Map<String, Object> exportedFailureSignals = (Map<String, Object>) fixture.get("failureSignals");
        Map<String, Object> exportedSignalDetails = (Map<String, Object>) exportedFailureSignals.get("details");
        List<Map<String, Object>> exportedAssertions =
                (List<Map<String, Object>>) fixture.get("regressionAssertions");
        Map<String, Object> exportedExpected = (Map<String, Object>) exportedAssertions.get(0).get("expected");
        assertThat(exportedSignalDetails).containsEntry("status", "сигнал исходный");
        assertThat(exportedExpected).containsEntry("status", "проверка исходная");
        assertThatThrownBy(() -> exportedSignalDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedExpected.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
