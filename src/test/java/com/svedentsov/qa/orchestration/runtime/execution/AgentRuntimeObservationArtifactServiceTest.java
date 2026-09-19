package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeObservationArtifactServiceTest {

    @Test
    void keepsSmallObservationInline() {
        AgentRuntimeArtifactStore artifactStore = mock(AgentRuntimeArtifactStore.class);
        AgentRuntimeObservationArtifactService service = new AgentRuntimeObservationArtifactService(artifactStore);
        AgentRuntimeObservation observation = observation("small answer");

        AgentRuntimeObservation result = service.withArtifactBackedOutput(observation, stateWithoutPreviousObservations());

        assertThat(result).isSameAs(observation);
    }

    @Test
    void storesLargeObservationAsArtifactAndKeepsTraceContentSmall() {
        AgentRuntimeArtifactStore artifactStore = storeBackedByMemory();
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
        assertThat(result.details().get("artifactPreview").toString().contains(hiddenTail)).isFalse();
        String artifactId = result.details().get("artifactId").toString();
        AgentRuntimeArtifact artifact = artifactStore.find(artifactId);
        assertThat(artifact).isNotNull();
        assertThat(artifact.originalLength()).isEqualTo(largeAnswer.length());
        assertThat(artifact.preview().contains(hiddenTail)).isFalse();
        assertThat(artifact.metadata()).doesNotContainKey("rawContentInTrace");
        assertThat(result.messageContent()).contains(artifactId);
        assertThat(result.messageContent().contains(largeAnswer)).isFalse();
        assertThat(result.messageContent().contains(hiddenTail)).isFalse();
        assertThat(result.summary()).contains(artifactId);
        assertThat(result.summary().contains(largeAnswer)).isFalse();
        assertThat(result.summary().contains(hiddenTail)).isFalse();
    }

    @Test
    void storesObservationWhenAggregateOutputBudgetIsExceeded() {
        AgentRuntimeArtifactStore artifactStore = storeBackedByMemory();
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

    private AgentRuntimeArtifactStore storeBackedByMemory() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        Map<String, AgentRuntimeArtifact> stored = new HashMap<>();
        AtomicInteger sequence = new AtomicInteger();
        when(store.store(anyString(), anyString(), anyString(), anyMap())).thenAnswer(invocation -> {
            String kind = invocation.getArgument(0);
            String content = invocation.getArgument(1);
            String preview = invocation.getArgument(2);
            @SuppressWarnings("unchecked")
            Map<String, Object> metadata = invocation.getArgument(3);
            String artifactId = "runtime-artifact-v2-test-" + sequence.incrementAndGet();
            AgentRuntimeArtifact artifact = new AgentRuntimeArtifact(
                    artifactId,
                    kind,
                    sha256(content),
                    content.length(),
                    preview,
                    Instant.parse("2026-09-19T00:00:00Z"),
                    metadata,
                    "text/plain; charset=UTF-8",
                    "runtime-artifact-v1",
                    "db://agent-runtime-artifacts/" + artifactId,
                    Instant.parse("2026-10-19T00:00:00Z"),
                    com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactResolutionStatus.RESOLVED
            );
            stored.put(artifactId, artifact);
            return artifact;
        });
        when(store.find(anyString())).thenAnswer(invocation -> stored.get(invocation.getArgument(0)));
        return store;
    }

    private String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }
}
