package com.svedentsov.qa.orchestration.runtime.evidence;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCitationProjectorTest {

    @Test
    void projectsCanonicalLineageWithoutDroppingStableIdentifiers() {
        AgentRuntimeCitation citation = new AgentRuntimeCitation(
                UUID.randomUUID(), UUID.randomUUID(), 2, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "chunk-7", "a".repeat(64), "verified excerpt", "guide.txt", 0.87d
        );

        var projected = AgentRuntimeCitationProjector.project(List.of(citation)).getFirst();

        assertThat(projected.sourceName()).isEqualTo("guide.txt");
        assertThat(projected.textSnippet()).isEqualTo("verified excerpt");
        assertThat(projected.chunkId()).isEqualTo("chunk-7");
        assertThat(projected.similarityScore()).isEqualTo(0.87f);
        assertThat(projected.metadata())
                .containsEntry("provenance", AgentRuntimeCitationProjector.PROVENANCE)
                .containsEntry("citationId", citation.citationId().toString())
                .containsEntry("evidenceId", citation.evidenceId().toString())
                .containsEntry("sourceId", citation.sourceId().toString())
                .containsEntry("versionId", citation.versionId().toString())
                .containsEntry("contentHash", citation.contentHash())
                .containsEntry("ordinal", 2);
    }
}
