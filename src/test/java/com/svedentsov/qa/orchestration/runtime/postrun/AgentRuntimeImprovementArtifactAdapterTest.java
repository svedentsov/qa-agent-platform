package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifact;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactContent;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactResolutionStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeImprovementArtifactAdapterTest {

    @Test
    void verifiesArtifactOnlyWhenIdentityAndEveryScopeCoordinateMatchExactly() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        String artifactId = "runtime-artifact-v2-verified";
        AgentRuntimeArtifact artifact = artifact(artifactId, Map.of(
                "tenantId", "tenant-a",
                "projectId", "project-a",
                "workspaceId", "workspace-a",
                "sessionId", "session-a"
        ));
        when(store.resolve(artifactId, "tenant-a", "project-a", "session-a"))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED,
                        artifact,
                        "verified content"
                ));

        var evidence = new AgentRuntimeImprovementArtifactAdapter(store).verify(
                artifactId,
                new ImprovementScope("tenant-a", "project-a", "workspace-a", "session-a")
        );

        assertThat(evidence.verified()).isTrue();
        assertThat(evidence.verificationStatus()).isEqualTo("RESOLVED");
    }

    @Test
    void rejectsResolvedArtifactWhenTrustedScopeMetadataIsMissing() {
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        String artifactId = "runtime-artifact-v2-unscoped";
        when(store.resolve(artifactId, "tenant-a", "project-a", "session-a"))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED,
                        artifact(artifactId, Map.of()),
                        "verified content"
                ));

        var evidence = new AgentRuntimeImprovementArtifactAdapter(store).verify(
                artifactId,
                new ImprovementScope("tenant-a", "project-a", "workspace-a", "session-a")
        );

        assertThat(evidence.verified()).isFalse();
        assertThat(evidence.verificationStatus()).isEqualTo("SCOPE_IDENTITY_MISMATCH");
    }

    @Test
    void preservesEveryResolutionStatusAndRejectsEachIdentityCoordinateMismatch() {
        String artifactId = "runtime-artifact-v2-boundary";
        ImprovementScope scope = new ImprovementScope(
                "tenant-a",
                "project-a",
                "workspace-a",
                "session-a"
        );
        for (AgentRuntimeArtifactResolutionStatus status : List.of(
                AgentRuntimeArtifactResolutionStatus.NOT_FOUND,
                AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE,
                AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH,
                AgentRuntimeArtifactResolutionStatus.EXPIRED,
                AgentRuntimeArtifactResolutionStatus.ACCESS_DENIED
        )) {
            AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
            when(store.resolve(artifactId, "tenant-a", "project-a", "session-a"))
                    .thenReturn(new AgentRuntimeArtifactContent(status, null, null));
            var evidence = new AgentRuntimeImprovementArtifactAdapter(store).verify(artifactId, scope);
            assertThat(evidence.verificationStatus()).isEqualTo(status.name());
            assertThat(evidence.kind()).isEmpty();
            assertThat(evidence.contentHash()).isEmpty();
            assertThat(evidence.schemaVersion()).isEmpty();
            assertThat(evidence.createdAt()).isNull();
            assertThat(evidence.expiresAt()).isNull();
            assertThat(evidence.metadata()).isEmpty();
        }

        Map<String, Object> matching = Map.of(
                "tenantId", "tenant-a",
                "projectId", "project-a",
                "workspaceId", "workspace-a",
                "sessionId", "session-a"
        );
        for (String mismatch : List.of(
                "artifactId",
                "tenantId",
                "projectId",
                "workspaceId",
                "sessionId"
        )) {
            Map<String, Object> metadata = new LinkedHashMap<>(matching);
            if (!mismatch.equals("artifactId")) {
                metadata.put(mismatch, "different");
            }
            String storedId = mismatch.equals("artifactId") ? "different" : artifactId;
            AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
            when(store.resolve(artifactId, "tenant-a", "project-a", "session-a"))
                    .thenReturn(new AgentRuntimeArtifactContent(
                            AgentRuntimeArtifactResolutionStatus.RESOLVED,
                            artifact(storedId, metadata),
                            "content"
                    ));
            assertThat(new AgentRuntimeImprovementArtifactAdapter(store).verify(artifactId, scope)
                    .verificationStatus()).isEqualTo("SCOPE_IDENTITY_MISMATCH");
        }
    }

    @Test
    void nullScopeMatchesOnlyAnUnscopedArtifactAndNullArtifactFailsClosed() {
        String artifactId = "runtime-artifact-v2-unscoped";
        AgentRuntimeArtifactStore store = mock(AgentRuntimeArtifactStore.class);
        when(store.resolve(artifactId, null, null, null))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED,
                        artifact(artifactId, Map.of()),
                        "content"
                ));
        assertThat(new AgentRuntimeImprovementArtifactAdapter(store).verify(artifactId, null)
                .verificationStatus()).isEqualTo("RESOLVED");

        AgentRuntimeArtifactStore missing = mock(AgentRuntimeArtifactStore.class);
        when(missing.resolve(artifactId, null, null, null))
                .thenReturn(new AgentRuntimeArtifactContent(
                        AgentRuntimeArtifactResolutionStatus.RESOLVED,
                        null,
                        ""
                ));
        assertThat(new AgentRuntimeImprovementArtifactAdapter(missing).verify(artifactId, null)
                .verificationStatus()).isEqualTo("SCOPE_IDENTITY_MISMATCH");
    }

    private AgentRuntimeArtifact artifact(String artifactId, Map<String, Object> metadata) {
        Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
        return new AgentRuntimeArtifact(
                artifactId,
                "runtime-observation",
                "a".repeat(64),
                16,
                "preview",
                createdAt,
                metadata,
                "text/plain",
                "runtime-artifact-v1",
                "/trusted/artifact",
                createdAt.plusSeconds(3600),
                AgentRuntimeArtifactResolutionStatus.RESOLVED
        );
    }
}
