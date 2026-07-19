package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceChangeSetCaptureContractsTest {

    @Test
    void acceptsOnlySafeDistinctGitReferences() {
        AssistantScope scope = scope();
        var command = new WorkspaceChangeSetCaptureContracts.StartCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                scope, "refs/heads/main", "HEAD", "qa-user", "capture-1");

        assertThat(command.baseRef()).isEqualTo("refs/heads/main");
        assertThatThrownBy(() -> new WorkspaceChangeSetCaptureContracts.StartCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                scope, "../main", "HEAD", "qa-user", "capture-2"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceChangeSetCaptureContracts.StartCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                scope, "HEAD", "HEAD", "qa-user", "capture-3"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void repositoryIdentityIsOpaqueAndEvidenceHashChangesWithEveryBoundCoordinate() {
        String repositoryId = WorkspaceChangeSetCaptureHashing.repositoryId("C:\\secret\\project");
        Instant observedAt = Instant.parse("2026-07-13T10:15:30Z");
        String first = WorkspaceChangeSetCaptureHashing.evidenceHash(
                "a".repeat(64), "b".repeat(40), "c".repeat(40), observedAt);
        String changedInput = WorkspaceChangeSetCaptureHashing.evidenceHash(
                "d".repeat(64), "b".repeat(40), "c".repeat(40), observedAt);

        assertThat(repositoryId).matches("local:[0-9a-f]{64}")
                .doesNotContain("secret", "project", "C:");
        assertThat(first).matches("[0-9a-f]{64}").isNotEqualTo(changedInput);
    }

    @Test
    void nonSuccessfulCaptureCannotExposeAContextClaim() {
        assertThatThrownBy(() -> new WorkspaceChangeSetCaptureContracts.CaptureView(
                UUID.randomUUID(), UUID.randomUUID(),
                WorkspaceChangeSetCaptureContracts.CaptureStatus.FAILED,
                "local:" + "a".repeat(64), "main", "HEAD", "qa-user",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant
                        .QaAssistantContracts.ContextClaim(
                        com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant
                                .QaAssistantContracts.ContextKind.CHANGE_SET,
                        UUID.randomUUID().toString(), UUID.randomUUID().toString(), 1)),
                Optional.of("CONTEXT_CAPTURE_FAILED"), Instant.now(), Optional.of(Instant.now())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private AssistantScope scope() {
        return new AssistantScope("tenant-a", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }
}
