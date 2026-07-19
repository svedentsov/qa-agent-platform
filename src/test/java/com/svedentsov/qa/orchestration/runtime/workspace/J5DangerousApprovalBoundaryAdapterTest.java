package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityEnvironment;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityJourneySnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityTestPlan;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator.ApprovalState;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J5DangerousApprovalBoundaryAdapterTest {

    @Test
    void raisesDurableNonTerminalPauseForTheExactDangerousScenarioSet() {
        Fixture fixture = fixture();
        J5DangerousApprovalCoordinator coordinator = mock(J5DangerousApprovalCoordinator.class);
        when(coordinator.register(any())).thenAnswer(invocation -> {
            var registration = invocation.getArgument(0,
                J5DangerousApprovalCoordinator.RegisterCommand.class);
            return Mono.just(new J5DangerousApprovalCoordinator.Registration(
                registration.pauseId(), registration.approvalId(), UUID.randomUUID(),
                UUID.randomUUID(), targetHash(fixture, registration), "creator",
                Instant.parse("2026-07-13T10:00:00Z"),
                Instant.parse("2026-07-14T10:00:00Z"), true));
        });
        when(coordinator.claim(any())).thenReturn(Mono.empty());
        J5DangerousApprovalCoordinator.PauseView view = mock(
            J5DangerousApprovalCoordinator.PauseView.class);
        when(view.approvalState()).thenReturn(ApprovalState.PENDING);
        when(coordinator.find(any())).thenReturn(Mono.just(view));

        var source = new J5DangerousApprovalBoundaryAdapter(coordinator);

        assertThatThrownBy(() -> source.authorize(
                new J5SecurityDangerousApprovalBoundary.ApprovalCommand(
                    fixture.command(), fixture.snapshot())).block())
            .isInstanceOf(WorkspaceJourneyApprovalPauseException.class)
            .satisfies(error -> {
                var pause = (WorkspaceJourneyApprovalPauseException) error;
                assertThat(pause.flowId()).isEqualTo(J5DangerousApprovalCoordinator.FLOW_ID);
                assertThat(pause.failureCode())
                    .isEqualTo("J5_DANGEROUS_ACTION_APPROVAL_PENDING");
            });
    }

    @Test
    void returnsOnlyAnExactAuthoritativeIndependentDecisionAsVerifiedEvidence() {
        Fixture fixture = fixture();
        J5DangerousApprovalCoordinator coordinator = mock(J5DangerousApprovalCoordinator.class);
        Instant decidedAt = Instant.parse("2026-07-13T10:00:00Z");
        when(coordinator.register(any())).thenAnswer(invocation -> {
            var registration = invocation.getArgument(0,
                J5DangerousApprovalCoordinator.RegisterCommand.class);
            return Mono.just(new J5DangerousApprovalCoordinator.Registration(
                registration.pauseId(), registration.approvalId(), UUID.randomUUID(),
                UUID.randomUUID(), targetHash(fixture, registration), "creator",
                decidedAt.minusSeconds(60), decidedAt.plusSeconds(3600), false));
        });
        when(coordinator.claim(any())).thenAnswer(invocation -> {
            UUID pauseId = invocation.getArgument(0, UUID.class);
            UUID approvalId = stableId("j5-dangerous-approval", pauseId,
                fixture.plan().dangerousScenarioSetHash());
            return Mono.just(new J5DangerousApprovalCoordinator.StoredClaim(
                approvalId, fixture.snapshot().snapshotHash(), fixture.scope().scopeHash(),
                fixture.plan().planHash(), fixture.environment().environmentHash(),
                fixture.plan().dangerousScenarioSetHash(), "independent-reviewer",
                ApprovalDecision.APPROVED, decidedAt, "9".repeat(64)));
        });

        var claim = new J5DangerousApprovalBoundaryAdapter(coordinator).authorize(
            new J5SecurityDangerousApprovalBoundary.ApprovalCommand(
                fixture.command(), fixture.snapshot())).block();

        assertThat(claim.actorId()).isEqualTo("independent-reviewer");
        assertThat(claim.decision()).isEqualTo(ApprovalDecision.APPROVED);
        assertThat(claim.evidence().integrity()).isEqualTo(EvidenceIntegrity.VERIFIED);
        assertThat(claim.evidence().kind()).isEqualTo(EvidenceKind.APPROVAL);
        assertThat(claim.evidence().contentHash())
            .isEqualTo(fixture.plan().dangerousScenarioSetHash());
        assertThat(claim.evidence().observedAt()).isEqualTo(decidedAt);
    }

    private Fixture fixture() {
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        Command command = mock(Command.class);
        when(command.workspaceId()).thenReturn(workspaceId);
        when(command.runId()).thenReturn(runId);
        when(command.stepId()).thenReturn(stepId);
        DataScope scope = new DataScope("tenant-a", "project-a", workspaceId);
        SecurityTestPlan plan = mock(SecurityTestPlan.class);
        when(plan.dangerousScenarioIds()).thenReturn(List.of("scenario-1"));
        when(plan.dangerousScenarioSetHash()).thenReturn("4".repeat(64));
        when(plan.planHash()).thenReturn("5".repeat(64));
        SecurityEnvironment environment = mock(SecurityEnvironment.class);
        when(environment.environmentHash()).thenReturn("6".repeat(64));
        SecurityJourneySnapshot snapshot = mock(SecurityJourneySnapshot.class);
        when(snapshot.stage()).thenReturn(JourneyStage.PLANNED);
        when(snapshot.plan()).thenReturn(plan);
        when(snapshot.environment()).thenReturn(environment);
        when(snapshot.scope()).thenReturn(scope);
        when(snapshot.journeyId()).thenReturn(UUID.randomUUID());
        when(snapshot.snapshotHash()).thenReturn("7".repeat(64));
        return new Fixture(command, snapshot, scope, plan, environment);
    }

    private String targetHash(
        Fixture fixture,
        J5DangerousApprovalCoordinator.RegisterCommand registration
    ) {
        return sha256(String.join("\n", "j5-dangerous-approval-target-v1",
            registration.workspaceId().toString(), registration.workspaceRunId().toString(),
            registration.stepId().toString(), fixture.snapshot().journeyId().toString(),
            fixture.snapshot().snapshotHash(), fixture.scope().scopeHash(),
            fixture.plan().planHash(), fixture.environment().environmentHash(),
            fixture.plan().dangerousScenarioSetHash()));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder canonical = new StringBuilder(namespace);
        for (Object value : values) canonical.append('\0').append(value);
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private record Fixture(
        Command command,
        SecurityJourneySnapshot snapshot,
        DataScope scope,
        SecurityTestPlan plan,
        SecurityEnvironment environment
    ) { }
}
