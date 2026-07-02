package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeArtifactStoreTest {

    @Test
    void storesLargeObservationAsPreviewPlusArtifactMetadata() {
        AgentRuntimeArtifactStore store = new AgentRuntimeArtifactStore();
        String content = "A".repeat(5_000);

        AgentRuntimeArtifact artifact = store.store(
                "capability-output",
                content,
                content.substring(0, 120),
                Map.of("rawContentInTrace", false, "source", "test")
        );

        assertThat(artifact.artifactId()).startsWith("runtime-artifact-");
        assertThat(artifact.kind()).isEqualTo("capability-output");
        assertThat(artifact.contentHash()).hasSize(64);
        assertThat(artifact.originalLength()).isEqualTo(5_000);
        assertThat(artifact.preview()).hasSize(120);
        assertThat(artifact.metadata())
                .containsEntry("rawContentInTrace", false)
                .containsEntry("source", "test");
        assertThat(store.find(artifact.artifactId())).isEqualTo(artifact);
        assertThat(store.find("missing")).isNull();
    }
}
