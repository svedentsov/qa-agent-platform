package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeArtifactStoreTest {

    @TempDir
    Path tempDir;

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

    @Test
    void payloadSurvivesStoreRestartAndPassesChecksumRoundTrip() {
        AgentRuntimeArtifactStore first = store(Duration.ofDays(30));
        AgentRuntimeArtifact artifact = first.store(
                "test-report", "full durable payload", "preview",
                Map.of("tenantId", "tenant-a", "projectId", "project-a", "sessionId", "session-a")
        );

        AgentRuntimeArtifactStore restarted = store(Duration.ofDays(30));
        AgentRuntimeArtifactContent content = restarted.resolve(
                artifact.artifactId(), "tenant-a", "project-a", "session-a"
        );

        assertThat(content.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.RESOLVED);
        assertThat(content.content()).isEqualTo("full durable payload");
        assertThat(content.artifact().contentHash()).isEqualTo(artifact.contentHash());
        assertThat(content.artifact().contentLocation()).isNotBlank();
    }

    @Test
    void enforcesAclAndMarksLegacyReferenceExplicitly() {
        AgentRuntimeArtifactStore store = store(Duration.ofDays(30));
        AgentRuntimeArtifact artifact = store.store(
                "test-report", "secret scoped payload", "preview", Map.of("tenantId", "tenant-a")
        );

        assertThat(store.resolve(artifact.artifactId(), "tenant-b", null, null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.ACCESS_DENIED);
        assertThat(store.resolve("runtime-artifact-old-reference", null, null, null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.UNRESOLVABLE_LEGACY_REFERENCE);
    }

    @Test
    void checksumMismatchFailsClosedWithoutReturningPayload() throws Exception {
        AgentRuntimeArtifactStore store = store(Duration.ofDays(30));
        AgentRuntimeArtifact artifact = store.store("test-report", "original", "preview", Map.of());
        Path file = Path.of(artifact.contentLocation());
        String envelope = Files.readString(file).replace("b3JpZ2luYWw=", "dGFtcGVyZWQ=");
        Files.writeString(file, envelope);

        AgentRuntimeArtifactContent resolution = store.resolve(artifact.artifactId(), null, null, null);
        assertThat(resolution.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH);
        assertThat(resolution.content()).isEmpty();
    }

    @Test
    void retentionDeletesExpiredEnvelopeAndWritesAudit() {
        AgentRuntimeArtifactStore store = store(Duration.ofDays(1));
        AgentRuntimeArtifact artifact = store.store("test-report", "payload", "preview", Map.of());

        assertThat(store.deleteExpired(Instant.now().plus(Duration.ofDays(2)), "retention-test")).isEqualTo(1);
        assertThat(store.resolve(artifact.artifactId(), null, null, null).status())
                .isEqualTo(AgentRuntimeArtifactResolutionStatus.NOT_FOUND);
        assertThat(tempDir.resolve("artifact-audit.log")).content().contains("DELETE_EXPIRED", artifact.artifactId());
    }

    @Test
    void inventoryClassifiesCorruptionAndWritesAppendOnlyAuditEvidence() throws Exception {
        AgentRuntimeArtifactStore store = store(Duration.ofDays(30));
        AgentRuntimeArtifact verified = store.store("test-report", "verified", "preview", Map.of());
        AgentRuntimeArtifact corrupt = store.store("test-report", "original", "preview", Map.of());
        Path corruptFile = Path.of(corrupt.contentLocation());
        Files.writeString(corruptFile, Files.readString(corruptFile).replace("b3JpZ2luYWw=", "dGFtcGVyZWQ="));

        var inventory = store.auditInventory("integrity-test");

        assertThat(inventory).anySatisfy(entry -> {
            assertThat(entry.artifactId()).isEqualTo(verified.artifactId());
            assertThat(entry.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.RESOLVED);
            assertThat(entry.excludedFromEvidence()).isFalse();
        }).anySatisfy(entry -> {
            assertThat(entry.artifactId()).isEqualTo(corrupt.artifactId());
            assertThat(entry.status()).isEqualTo(AgentRuntimeArtifactResolutionStatus.CHECKSUM_MISMATCH);
            assertThat(entry.excludedFromEvidence()).isTrue();
            assertThat(entry.remediation()).isNotBlank();
        });
        assertThat(tempDir.resolve("artifact-integrity-audit.jsonl")).content()
                .contains("INTEGRITY_CLASSIFIED", verified.artifactId(), corrupt.artifactId(), "ARTIFACT_CORRUPT");
    }

    private AgentRuntimeArtifactStore store(Duration retention) {
        return new AgentRuntimeArtifactStore(tempDir, retention, new ObjectMapper().findAndRegisterModules());
    }
}
