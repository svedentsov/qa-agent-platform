package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeObservationArtifactServiceTest {

    @Test
    void keepsSmallObservationInline() {
        AgentRuntimeArtifactStore artifactStore = new AgentRuntimeArtifactStore();
        AgentRuntimeObservationArtifactService service = new AgentRuntimeObservationArtifactService(artifactStore);
        AgentRuntimeObservation observation = observation("small answer");

        AgentRuntimeObservation result = service.withArtifactBackedOutput(observation, stateWithoutPreviousObservations());

        assertThat(result).isSameAs(observation);
    }

    @Test
    void storesLargeObservationAsArtifactAndKeepsTraceContentSmall() {
        AgentRuntimeArtifactStore artifactStore = new AgentRuntimeArtifactStore();
        AgentRuntimeObservationArtifactService service = new AgentRuntimeObservationArtifactService(artifactStore);
        String hiddenTail = "RAW_ARTIFACT_PREVIEW_TAIL_SHOULD_NOT_APPEAR";
        String largeAnswer = "SAFE_ARTIFACT_PREVIEW_BEGIN "
                + "A".repeat(AgentRuntimeObservationArtifactService.MAX_INLINE_OBSERVATION_CHARS + 1)
                + hiddenTail;

        AgentRuntimeObservation result = service.withArtifactBackedOutput(
                observation(largeAnswer),
                stateWithoutPreviousObservations()
        );

        assertThat(result.details())
                .containsEntry("artifactBacked", true)
                .containsEntry("artifactReason", "single_observation_limit")
                .containsEntry("artifactRawContentInTrace", false)
                .containsEntry("artifactPreviewRedacted", true)
                .containsEntry("artifactPreviewTruncated", true);
        assertThat(result.details().get("artifactPreview").toString())
                .contains("SAFE_ARTIFACT_PREVIEW_BEGIN")
                .doesNotContain(hiddenTail);
        String artifactId = result.details().get("artifactId").toString();
        AgentRuntimeArtifact artifact = artifactStore.find(artifactId);
        assertThat(artifact).isNotNull();
        assertThat(artifact.originalLength()).isEqualTo(largeAnswer.length());
        assertThat(artifact.preview()).contains("SAFE_ARTIFACT_PREVIEW_BEGIN").doesNotContain(hiddenTail);
        assertThat(result.messageContent()).contains(artifactId);
        assertThat(result.messageContent()).doesNotContain(largeAnswer);
        assertThat(result.messageContent()).doesNotContain(hiddenTail);
        assertThat(result.summary())
                .contains(artifactId)
                .doesNotContain(largeAnswer)
                .doesNotContain(hiddenTail);
    }

    @Test
    void storesObservationWhenAggregateOutputBudgetIsExceeded() {
        AgentRuntimeArtifactStore artifactStore = new AgentRuntimeArtifactStore();
        AgentRuntimeObservationArtifactService service = new AgentRuntimeObservationArtifactService(artifactStore);
        AgentRuntimeObservation previous = observation("P".repeat(11_500));
        AgentRuntimeObservation current = observation("B".repeat(600));

        AgentRuntimeObservation result = service.withArtifactBackedOutput(
                current,
                new AgentRuntimeState(null, null, null, List.of(previous), 1)
        );

        assertThat(result.details())
                .containsEntry("artifactBacked", true)
                .containsEntry("artifactReason", "aggregate_turn_output_budget")
                .containsEntry("aggregateOutputBudgetChars", AgentRuntimeObservationArtifactService.MAX_AGGREGATE_OBSERVATION_CHARS)
                .containsEntry("aggregateOutputCharsBefore", 11_500)
                .containsEntry("aggregateOutputCharsAfter", 12_100);
    }

    private AgentRuntimeObservation observation(String content) {
        return new AgentRuntimeObservation(
                "CALL_AGENT",
                AgentRuntimeObservation.Status.SUCCESS,
                "ok",
                Map.of(),
                "tool",
                "CALL_AGENT",
                content,
                content
        );
    }

    private AgentRuntimeState stateWithoutPreviousObservations() {
        return new AgentRuntimeState(null, null, null, List.of(), 0);
    }
}
