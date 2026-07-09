package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeArtifactTraceDetailsTest {

    @Test
    void exportsArtifactDetailsWithoutRawContent() {
        AgentRuntimeArtifact artifact = new AgentRuntimeArtifact(
                "runtime-artifact-1",
                "runtime-observation",
                "hash-1",
                5_000,
                "preview",
                Instant.parse("2026-06-29T10:00:00Z"),
                Map.of()
        );

        Map<String, Object> details = AgentRuntimeArtifactTraceDetails.from(
                artifact,
                "single_observation_limit",
                12_000,
                100,
                5_100
        ).toMap();

        assertThat(details)
                .containsEntry("artifactBacked", true)
                .containsEntry("artifactReason", "single_observation_limit")
                .containsEntry("artifactId", "runtime-artifact-1")
                .containsEntry("artifactContentHash", "hash-1")
                .containsEntry("artifactOriginalLength", 5_000)
                .containsEntry("artifactPreviewLength", 7)
                .containsEntry("artifactPreview", "preview")
                .containsEntry("artifactPreviewTruncated", true)
                .containsEntry("artifactPreviewRedacted", true)
                .containsEntry("artifactRawContentInTrace", false)
                .containsEntry("aggregateOutputBudgetApplied", true)
                .containsEntry("aggregateOutputBudgetChars", 12_000)
                .containsEntry("aggregateOutputCharsBefore", 100)
                .containsEntry("aggregateOutputCharsAfter", 5_100);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsArtifactHandleFieldsBeforeExportingTraceDetails() {
        AgentRuntimeArtifact artifact = new AgentRuntimeArtifact(
                "runtime TOKEN_SECRET_ARTIFACT_TRACE_20260630",
                "runtime-observation",
                "hash TOKEN_SECRET_ARTIFACT_TRACE_20260630",
                5_000,
                "preview TOKEN_SECRET_ARTIFACT_TRACE_20260630",
                Instant.parse("2026-06-29T10:00:00Z"),
                Map.of()
        );

        Map<String, Object> details = AgentRuntimeArtifactTraceDetails.from(
                artifact,
                "reason TOKEN_SECRET_ARTIFACT_TRACE_20260630",
                12_000,
                100,
                5_100
        ).toMap();

        assertThat(details.toString())
                .doesNotContain("TOKEN_SECRET_ARTIFACT_TRACE_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("artifactRawContentInTrace", false)
                .containsEntry("artifactPreview", "preview " + AgentRuntimeRedactor.REDACTED)
                .containsEntry("artifactPreviewRedacted", true)
                .containsEntry("artifactPreviewLength", "preview TOKEN_SECRET_ARTIFACT_TRACE_20260630".length())
                .containsEntry("aggregateOutputBudgetChars", 12_000);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
