package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceExecutionContractsBoundaryTest {

    private static final String HASH = "a".repeat(64);

    @Test
    void routeArtifactAndHeartbeatNumericBoundariesAreStrict() {
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.RouteBinding(
                UUID.randomUUID(), WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                0, "definition", 1, HASH, HASH)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.RouteBinding(
                UUID.randomUUID(), WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                1, "definition", 0, HASH, HASH)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.ArtifactClaim(
                UUID.randomUUID(), "output", HASH, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.VerifiedArtifactReference(
                UUID.randomUUID(), "output", HASH, -1, "verification"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.HeartbeatCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "worker", -1, scope())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stepPlanNormalizesNullablePartsAndRejectsEveryDependencyViolation() {
        WorkspaceExecutionContracts.StepPlan normalized = step(
                UUID.randomUUID(), UUID.randomUUID(), "step", null, "agent", null, null);
        assertThat(normalized.dependsOnStepIds()).isEmpty();
        assertThat(normalized.input()).isEmpty();
        assertThat(normalized.traceId()).isEmpty();
        assertThat(normalized.capabilityProfile()).isEqualTo("AGENT");

        UUID stepId = UUID.randomUUID();
        assertInvalidStep(stepId, java.util.Arrays.asList((UUID) null), "dependencies");
        UUID parent = UUID.randomUUID();
        assertInvalidStep(stepId, List.of(parent, parent), "dependencies");
        assertInvalidStep(stepId, List.of(stepId), "dependencies");
        assertThatThrownBy(() -> step(
                UUID.randomUUID(), UUID.randomUUID(), "step", List.of(), "unsupported", Map.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("capabilityProfile");
        assertThatThrownBy(() -> step(
                UUID.randomUUID(), UUID.randomUUID(), "step", List.of(), "agent", Map.of(), "x".repeat(161)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("optional text");
    }

    @Test
    void runPlanRejectsEmptyDuplicateExternalAndCyclicGraphs() {
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.RunPlan(route(), profile(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1..256");

        WorkspaceExecutionContracts.StepPlan first = step(
                UUID.randomUUID(), UUID.randomUUID(), "first", List.of(), "agent", Map.of(), "trace");
        WorkspaceExecutionContracts.StepPlan duplicateStep = step(
                first.stepId(), UUID.randomUUID(), "second", List.of(), "agent", Map.of(), "trace");
        WorkspaceExecutionContracts.StepPlan duplicateTask = step(
                UUID.randomUUID(), first.queueTaskId(), "second", List.of(), "agent", Map.of(), "trace");
        WorkspaceExecutionContracts.StepPlan duplicateKey = step(
                UUID.randomUUID(), UUID.randomUUID(), "first", List.of(), "agent", Map.of(), "trace");
        for (List<WorkspaceExecutionContracts.StepPlan> invalid : List.of(
                java.util.Arrays.asList(first, null),
                List.of(first, duplicateStep),
                List.of(first, duplicateTask),
                List.of(first, duplicateKey))) {
            assertThatThrownBy(() -> new WorkspaceExecutionContracts.RunPlan(route(), profile(), invalid))
                    .isInstanceOf(RuntimeException.class);
        }

        WorkspaceExecutionContracts.StepPlan external = step(
                UUID.randomUUID(), UUID.randomUUID(), "external",
                List.of(UUID.randomUUID()), "agent", Map.of(), "trace");
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.RunPlan(route(), profile(), List.of(external)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside");

        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        WorkspaceExecutionContracts.StepPlan cyclicFirst = step(
                firstId, UUID.randomUUID(), "cycle-1", List.of(secondId), "agent", Map.of(), "trace");
        WorkspaceExecutionContracts.StepPlan cyclicSecond = step(
                secondId, UUID.randomUUID(), "cycle-2", List.of(firstId), "agent", Map.of(), "trace");
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.RunPlan(
                route(), profile(), List.of(cyclicFirst, cyclicSecond)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cycle");
    }

    @Test
    void workerReceiptRejectsFencingOutcomeAndArtifactSetViolations() {
        assertThatThrownBy(() -> receipt(-1, WorkspaceExecutionContracts.StepOutcome.FAILED, 1, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> receipt(1, WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 1, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exitCode 0");
        assertThat(receipt(1, WorkspaceExecutionContracts.StepOutcome.FAILED, 1, null).artifacts()).isEmpty();

        WorkspaceExecutionContracts.ArtifactClaim artifact = artifact();
        assertThatThrownBy(() -> receipt(
                1, WorkspaceExecutionContracts.StepOutcome.FAILED, 1, List.of(artifact, artifact)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bounded and unique");
        List<WorkspaceExecutionContracts.ArtifactClaim> tooMany = new ArrayList<>();
        for (int i = 0; i < 257; i++) {
            tooMany.add(artifact());
        }
        assertThatThrownBy(() -> receipt(
                1, WorkspaceExecutionContracts.StepOutcome.FAILED, 1, tooMany))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bounded and unique");
    }

    @Test
    void verifiedReceiptCompletionAndDispatchNormalizeAndRejectMismatches() {
        WorkspaceExecutionContracts.WorkerReceipt emptyReceipt = receipt(
                1, WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 0, List.of());
        WorkspaceExecutionContracts.VerifiedReceipt verified = new WorkspaceExecutionContracts.VerifiedReceipt(
                emptyReceipt, scope(), null, "verifier", HASH, Instant.now());
        assertThat(verified.artifacts()).isEmpty();

        WorkspaceExecutionContracts.WorkerReceipt claimed = receipt(
                1, WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 0, List.of(artifact()));
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.VerifiedReceipt(
                claimed, scope(), List.of(), "verifier", HASH, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("differ");

        WorkspaceExecutionContracts.CompletionResult completion =
                new WorkspaceExecutionContracts.CompletionResult(
                        UUID.randomUUID(), true, WorkspaceExecutionContracts.StepOutcome.SUCCEEDED,
                        null, null, null);
        assertThat(completion.openedTaskIds()).isEmpty();

        assertThat(new WorkspaceExecutionContracts.DispatchReport(0, 0, 0).processed()).isZero();
        assertDispatchInvalid(-1, 0, 0);
        assertDispatchInvalid(0, -1, 0);
        assertDispatchInvalid(0, 0, -1);
    }

    @Test
    void primitiveTextTokenHashAndUuidBoundariesFailClosed() {
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.Scope(
                "tenant", new UUID(0, 0), UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nil UUID");
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.FrozenProfileBinding(
                "bad value!", "fingerprint", HASH))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported characters");
        assertThatThrownBy(() -> step(
                UUID.randomUUID(), UUID.randomUUID(), "bad key!", List.of(), "agent", Map.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stepKey");
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.FrozenProfileBinding(
                "mode", "fingerprint", "not-a-hash"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SHA-256");
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.Scope(
                " ", UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1..120");
    }

    private void assertInvalidStep(UUID stepId, List<UUID> dependencies, String message) {
        assertThatThrownBy(() -> step(
                stepId, UUID.randomUUID(), "step", dependencies, "agent", Map.of(), null))
                .isInstanceOf(RuntimeException.class);
    }

    private void assertDispatchInvalid(int promoted, int processed, int failed) {
        assertThatThrownBy(() -> new WorkspaceExecutionContracts.DispatchReport(promoted, processed, failed))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private WorkspaceExecutionContracts.StepPlan step(
            UUID stepId,
            UUID taskId,
            String key,
            List<UUID> dependencies,
            String profile,
            Map<String, Object> input,
            String traceId
    ) {
        return new WorkspaceExecutionContracts.StepPlan(
                stepId, taskId, key, dependencies,
                "capability", "1", AgentCapabilityType.SYSTEM_AGENT,
                "agent", profile, input, traceId);
    }

    private WorkspaceExecutionContracts.RouteBinding route() {
        return new WorkspaceExecutionContracts.RouteBinding(
                UUID.randomUUID(), WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                1, "definition", 1, HASH, HASH);
    }

    private WorkspaceExecutionContracts.FrozenProfileBinding profile() {
        return new WorkspaceExecutionContracts.FrozenProfileBinding("mode", "fingerprint", HASH);
    }

    private WorkspaceExecutionContracts.Scope scope() {
        return new WorkspaceExecutionContracts.Scope("tenant", UUID.randomUUID(), UUID.randomUUID());
    }

    private WorkspaceExecutionContracts.ArtifactClaim artifact() {
        return new WorkspaceExecutionContracts.ArtifactClaim(
                UUID.randomUUID(), "output", HASH, 1);
    }

    private WorkspaceExecutionContracts.WorkerReceipt receipt(
            long fencingToken,
            WorkspaceExecutionContracts.StepOutcome outcome,
            int exitCode,
            List<WorkspaceExecutionContracts.ArtifactClaim> artifacts
    ) {
        return new WorkspaceExecutionContracts.WorkerReceipt(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), "worker", fencingToken,
                "capability", "1", HASH, HASH, outcome, exitCode, artifacts);
    }
}
