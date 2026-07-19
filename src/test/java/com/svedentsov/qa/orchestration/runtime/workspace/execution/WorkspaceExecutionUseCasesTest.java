package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceExecutionUseCasesTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void startBindsCanonicalPlanToFrozenRouteAndProfile() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceExecutionContracts.RunPlan plan = plan(List.of(
                step(UUID.randomUUID(), UUID.randomUUID(), "root", List.of())));
        WorkspaceExecutionContracts.StartCommand command = new WorkspaceExecutionContracts.StartCommand(
                UUID.randomUUID(), UUID.randomUUID(), "start-1", scope(), "qa-user",
                Instant.now().plusSeconds(600), plan);
        WorkspaceExecutionContracts.StartResult expected = new WorkspaceExecutionContracts.StartResult(
                command.runId(), true, List.of(plan.steps().getFirst().queueTaskId()));
        when(repository.start(eq(command), any())).thenAnswer(invocation -> {
            WorkspaceExecutionCodec.EncodedPayload encoded = invocation.getArgument(1);
            assertThat(encoded.json())
                    .contains("\"route\"")
                    .contains(plan.route().snapshotHash())
                    .contains("\"frozenProfile\"")
                    .contains(plan.profile().profileHash())
                    .contains("\"capabilityType\":\"TOOL_AGENT\"");
            return Mono.just(expected);
        });

        StepVerifier.create(new StartWorkspaceRunUseCase(repository, mapper).start(command))
                .expectNext(expected)
                .verifyComplete();
    }

    @Test
    void planRejectsMissingDependenciesCyclesAndDuplicateTaskIdentities() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        WorkspaceExecutionContracts.StepPlan missing = step(
                first, UUID.randomUUID(), "missing", List.of(UUID.randomUUID()));
        assertThatThrownBy(() -> plan(List.of(missing)))
                .hasMessageContaining("outside");

        WorkspaceExecutionContracts.StepPlan cycleFirst = step(
                first, UUID.randomUUID(), "first", List.of(second));
        WorkspaceExecutionContracts.StepPlan cycleSecond = step(
                second, UUID.randomUUID(), "second", List.of(first));
        assertThatThrownBy(() -> plan(List.of(cycleFirst, cycleSecond)))
                .hasMessageContaining("cycle");

        UUID sharedTask = UUID.randomUUID();
        assertThatThrownBy(() -> plan(List.of(
                step(first, sharedTask, "one", List.of()),
                step(second, sharedTask, "two", List.of())
        ))).hasMessageContaining("unique");
    }

    @Test
    void completionFailsClosedWithoutReceiptVerifier() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        CompleteWorkspaceStepUseCase useCase = new CompleteWorkspaceStepUseCase(
                repository, mapper, Optional.empty());

        StepVerifier.create(useCase.complete(receipt(), scope()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(WorkspaceExecutionException.class);
                    assertThat(((WorkspaceExecutionException) error).code())
                            .isEqualTo(WorkspaceExecutionFailureCode.RECEIPT_VERIFIER_UNAVAILABLE);
                })
                .verify();

        verify(repository, never()).complete(any(), any());
    }

    @Test
    void completionPersistsOnlyExactVerifierBackedReceipt() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceExecutionReceiptVerifier verifier = mock(WorkspaceExecutionReceiptVerifier.class);
        WorkspaceExecutionContracts.WorkerReceipt receipt = receipt();
        WorkspaceExecutionContracts.Scope scope = scope();
        WorkspaceExecutionContracts.ArtifactClaim claim = receipt.artifacts().getFirst();
        WorkspaceExecutionContracts.VerifiedReceipt verified = new WorkspaceExecutionContracts.VerifiedReceipt(
                receipt,
                scope,
                List.of(new WorkspaceExecutionContracts.VerifiedArtifactReference(
                        claim.artifactId(), claim.artifactType(), claim.contentHash(), claim.size(), "artifact-ledger-v1")),
                "workspace-receipt-verifier-v1",
                "d".repeat(64),
                Instant.parse("2026-07-11T10:00:00Z")
        );
        WorkspaceExecutionContracts.CompletionResult expected =
                new WorkspaceExecutionContracts.CompletionResult(
                        receipt.receiptId(), true, receipt.outcome(), List.of(), receipt.outcome(), UUID.randomUUID());
        when(verifier.verify(receipt, scope)).thenReturn(Mono.just(verified));
        when(repository.complete(eq(verified), any())).thenReturn(Mono.just(expected));
        CompleteWorkspaceStepUseCase useCase = new CompleteWorkspaceStepUseCase(
                repository, mapper, Optional.of(verifier));

        StepVerifier.create(useCase.complete(receipt, scope))
                .expectNext(expected)
                .verifyComplete();

        verify(repository).complete(eq(verified), any());
    }

    @Test
    void verifierCannotChangeReceiptOrScope() {
        WorkspaceExecutionRepository repository = mock(WorkspaceExecutionRepository.class);
        WorkspaceExecutionReceiptVerifier verifier = mock(WorkspaceExecutionReceiptVerifier.class);
        WorkspaceExecutionContracts.WorkerReceipt original = receipt();
        WorkspaceExecutionContracts.WorkerReceipt changed = new WorkspaceExecutionContracts.WorkerReceipt(
                original.receiptId(), original.workspaceId(), original.boardId(), original.runId(),
                original.stepId(), original.taskId(), original.workerId(), original.fencingToken(),
                original.capabilityId(), original.capabilityVersion(), original.inputHash(),
                "e".repeat(64), original.outcome(), original.exitCode(), original.artifacts());
        WorkspaceExecutionContracts.ArtifactClaim claim = changed.artifacts().getFirst();
        WorkspaceExecutionContracts.VerifiedReceipt untrusted = new WorkspaceExecutionContracts.VerifiedReceipt(
                changed, scope(), List.of(new WorkspaceExecutionContracts.VerifiedArtifactReference(
                claim.artifactId(), claim.artifactType(), claim.contentHash(), claim.size(), "verified")),
                "verifier", "f".repeat(64), Instant.now());
        when(verifier.verify(original, scope())).thenReturn(Mono.just(untrusted));
        CompleteWorkspaceStepUseCase useCase = new CompleteWorkspaceStepUseCase(
                repository, mapper, Optional.of(verifier));

        StepVerifier.create(useCase.complete(original, scope()))
                .expectErrorSatisfies(error -> assertThat(((WorkspaceExecutionException) error).code())
                        .isEqualTo(WorkspaceExecutionFailureCode.RECEIPT_REJECTED))
                .verify();
        verify(repository, never()).complete(any(), any());
    }

    private WorkspaceExecutionContracts.Scope scope() {
        return new WorkspaceExecutionContracts.Scope(
                "tenant-a",
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                UUID.fromString("20000000-0000-0000-0000-000000000001"));
    }

    private WorkspaceExecutionContracts.WorkerReceipt receipt() {
        return new WorkspaceExecutionContracts.WorkerReceipt(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), "worker-a", 3,
                "junit-runner", "1.2.3", "a".repeat(64), "b".repeat(64),
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 0,
                List.of(new WorkspaceExecutionContracts.ArtifactClaim(
                        UUID.randomUUID(), "test-report", "c".repeat(64), 512))
        );
    }

    private WorkspaceExecutionContracts.StepPlan step(
            UUID stepId,
            UUID taskId,
            String key,
            List<UUID> dependencies
    ) {
        return new WorkspaceExecutionContracts.StepPlan(
                stepId, taskId, key, dependencies,
                "junit-runner", "1.2.3", AgentCapabilityType.TOOL_AGENT,
                "worker-agent", "TASK_WORKER",
                Map.of("command", "test"), "trace-1");
    }

    private WorkspaceExecutionContracts.RunPlan plan(List<WorkspaceExecutionContracts.StepPlan> steps) {
        return new WorkspaceExecutionContracts.RunPlan(
                new WorkspaceExecutionContracts.RouteBinding(
                        UUID.randomUUID(), WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                        1, "workspace.j1.requirements-to-tests", 1,
                        "a".repeat(64), "b".repeat(64)),
                new WorkspaceExecutionContracts.FrozenProfileBinding(
                        "AGENT_DEFAULT", "mode_123456789abc", "c".repeat(64)),
                steps);
    }
}
