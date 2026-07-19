package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceExecutionPersistenceBoundaryTest {

    @Test
    void storedArtifactMatchesOnlyEveryExactImmutableCoordinate() {
        WorkspaceExecutionArtifactStore.StoreCommand command = storeCommand("{\"ok\":true}");
        String hash = WorkspaceExecutionSnapshotHasher.sha256(command.payloadJson());
        int size = command.payloadJson().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        WorkspaceExecutionArtifactStore.StoredArtifact exact = artifact(command, hash, size, null);

        assertThat(exact.matches(command, hash, size)).isTrue();
        assertThat(exact.claim()).isEqualTo(new WorkspaceExecutionContracts.ArtifactClaim(
                command.artifactId(), command.artifactType(), hash, size));

        for (String mismatch : List.of(
                "artifactId", "workspaceId", "boardId", "runId", "stepId", "taskId",
                "tenantId", "projectId", "sessionId", "artifactType", "contentHash",
                "contentSize", "payloadJson")) {
            assertThat(artifact(command, hash, size, mismatch).matches(command, hash, size))
                    .as(mismatch)
                    .isFalse();
        }
    }

    @Test
    void storeRejectsOversizedPayloadBeforeDatabaseAndFindNullIsEmpty() {
        WorkspaceExecutionArtifactStore store = new WorkspaceExecutionArtifactStore(mock(DatabaseClient.class));

        StepVerifier.create(store.store(storeCommand("x".repeat(1_048_577))))
                .expectErrorMatches(error -> error instanceof WorkspaceExecutionException
                        && error.getMessage().contains("exceeds"))
                .verify();
        StepVerifier.create(store.find(null)).verifyComplete();
    }

    @Test
    void storeCommandRequiresNonBlankArtifactTypeAndPayload() {
        WorkspaceExecutionArtifactStore.StoreCommand valid = storeCommand("{}");
        assertThatThrownBy(() -> new WorkspaceExecutionArtifactStore.StoreCommand(
                valid.artifactId(), valid.workspaceId(), valid.boardId(), valid.runId(),
                valid.stepId(), valid.taskId(), valid.scope(), " ", valid.payloadJson(), valid.createdAt()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceExecutionArtifactStore.StoreCommand(
                valid.artifactId(), valid.workspaceId(), valid.boardId(), valid.runId(),
                valid.stepId(), valid.taskId(), valid.scope(), valid.artifactType(), null, valid.createdAt()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void heartbeatRejectsEveryInvalidTimingCombinationAndAcceptsValidOne() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceStepHeartbeat heartbeat = new WorkspaceStepHeartbeat(repository);
        WorkspaceExecutionContracts.HeartbeatCommand command = heartbeatCommand();
        List<Duration[]> invalid = java.util.Arrays.asList(
                new Duration[]{null, Duration.ofSeconds(2)},
                new Duration[]{Duration.ofSeconds(-1), Duration.ofSeconds(2)},
                new Duration[]{Duration.ZERO, Duration.ofSeconds(2)},
                new Duration[]{Duration.ofSeconds(1), null},
                new Duration[]{Duration.ofSeconds(1), Duration.ofSeconds(-1)},
                new Duration[]{Duration.ofSeconds(1), Duration.ZERO},
                new Duration[]{Duration.ofSeconds(2), Duration.ofSeconds(2)}
        );
        for (Duration[] durations : invalid) {
            StepVerifier.create(heartbeat.runWithPeriodicHeartbeat(
                            command, durations[0], durations[1], Mono.just("done")))
                    .expectErrorMatches(error -> error instanceof WorkspaceExecutionException
                            && error.getMessage().contains("Heartbeat interval"))
                    .verify();
        }

        when(repository.heartbeat(command, Duration.ofSeconds(2))).thenReturn(Mono.never());
        StepVerifier.create(heartbeat.runWithPeriodicHeartbeat(
                        command, Duration.ofSeconds(1), Duration.ofSeconds(2), Mono.just("done")))
                .expectNext("done")
                .verifyComplete();
    }

    @Test
    void heartbeatDelegatesAndRequiresArguments() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceStepHeartbeat heartbeat = new WorkspaceStepHeartbeat(repository);
        WorkspaceExecutionContracts.HeartbeatCommand command = heartbeatCommand();
        Instant extended = Instant.now().plusSeconds(10);
        when(repository.heartbeat(command, Duration.ofSeconds(5))).thenReturn(Mono.just(extended));

        StepVerifier.create(heartbeat.heartbeat(command, Duration.ofSeconds(5)))
                .expectNext(extended)
                .verifyComplete();
        assertThatThrownBy(() -> heartbeat.heartbeat(null, Duration.ofSeconds(5)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> heartbeat.runWithPeriodicHeartbeat(
                command, Duration.ofSeconds(1), Duration.ofSeconds(2), null))
                .isInstanceOf(NullPointerException.class);
    }

    private WorkspaceExecutionArtifactStore.StoreCommand storeCommand(String payload) {
        return new WorkspaceExecutionArtifactStore.StoreCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), scope(), "step-output", payload, Instant.now());
    }

    private WorkspaceExecutionArtifactStore.StoredArtifact artifact(
            WorkspaceExecutionArtifactStore.StoreCommand command,
            String hash,
            int size,
            String mismatch
    ) {
        return new WorkspaceExecutionArtifactStore.StoredArtifact(
                "artifactId".equals(mismatch) ? UUID.randomUUID() : command.artifactId(),
                "workspaceId".equals(mismatch) ? UUID.randomUUID() : command.workspaceId(),
                "boardId".equals(mismatch) ? UUID.randomUUID() : command.boardId(),
                "runId".equals(mismatch) ? UUID.randomUUID() : command.runId(),
                "stepId".equals(mismatch) ? UUID.randomUUID() : command.stepId(),
                "taskId".equals(mismatch) ? UUID.randomUUID() : command.taskId(),
                "tenantId".equals(mismatch) ? "other-tenant" : command.scope().tenantId(),
                "projectId".equals(mismatch) ? UUID.randomUUID() : command.scope().projectId(),
                "sessionId".equals(mismatch) ? UUID.randomUUID() : command.scope().sessionId(),
                "artifactType".equals(mismatch) ? "other-type" : command.artifactType(),
                "contentHash".equals(mismatch) ? "f".repeat(64) : hash,
                "contentSize".equals(mismatch) ? size + 1L : size,
                "payloadJson".equals(mismatch) ? "{}" : command.payloadJson(),
                command.createdAt());
    }

    private WorkspaceExecutionContracts.HeartbeatCommand heartbeatCommand() {
        return new WorkspaceExecutionContracts.HeartbeatCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "worker-1", 1, scope());
    }

    private WorkspaceExecutionContracts.Scope scope() {
        return new WorkspaceExecutionContracts.Scope("tenant-1", UUID.randomUUID(), UUID.randomUUID());
    }
}
