package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeTrajectoryArtifactFactoryTest {

    private final AgentRuntimeTrajectoryArtifactFactory factory = new AgentRuntimeTrajectoryArtifactFactory();

    @Test
    void summarizesNonStringEventNamesAndErrorTextThroughRuntimeHelper() {
        AgentRuntimeTrajectoryArtifactFactory.AgentRuntimeTrajectoryArtifacts artifacts = factory.build(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                InteractionMode.AGENT,
                "user content",
                "assistant content",
                List.of(Map.of(
                        "event", 101,
                        "details", Map.of("message", "exception boom")
                )),
                AgentContextReferences.empty()
        );

        assertThat(artifacts.status()).isEqualTo("FAILED");
        assertThat(artifacts.finalEvent()).isEqualTo("101");
        assertThat(artifacts.containsError()).isTrue();
        assertThat(artifacts.replayFixture().toMap())
                .containsEntry("finalEvent", "101")
                .containsEntry("expectedFinalEvent", "101");
        assertThat(artifacts.evalSummary().toMap())
                .containsEntry("finalEvent", "101")
                .containsEntry("containsError", true);
    }

    @Test
    void readsVerificationEvidenceFromTraceDetailsWithNormalizedNestedKeys() {
        Map<Object, Object> evidence = new LinkedHashMap<>();
        evidence.put(new KeyAlias("status"), "FRESH");
        evidence.put("verificationHash", null);
        evidence.put(null, "hidden");
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put(AgentTurnContextBuilder.VERIFICATION_EVIDENCE_KEY, evidence);

        AgentRuntimeTrajectoryArtifactFactory.AgentRuntimeTrajectoryArtifacts artifacts = factory.build(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                InteractionMode.AGENT,
                "user content",
                "assistant content",
                List.of(Map.of("event", "FINAL", "details", details)),
                AgentContextReferences.empty()
        );

        assertThat(artifacts.verificationEvidence())
                .containsEntry("status", "FRESH")
                .containsKey("verificationHash");
        assertThat(artifacts.verificationEvidence().get("verificationHash")).isNull();
        assertThat(artifacts.evalSummary().toMap()).containsEntry("evidenceFreshnessStatus", "FRESH");
    }

    private record KeyAlias(String key) {

        @Override
        public String toString() {
            return key;
        }
    }
}
