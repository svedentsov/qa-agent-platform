package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiApprovalTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RegressionAssessment;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RegressionPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ServerCiApprovalClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionHashing;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RegressionCiApprovalAdaptersTest {

    private static final UUID WORKSPACE_ID = uuid(1);
    private static final UUID RUN_ID = uuid(2);
    private static final UUID CI_STEP_ID = uuid(3);
    private static final UUID CI_REQUEST_ID = uuid(4);
    private static final UUID PAUSE_ID = uuid(5);
    private static final UUID APPROVAL_ID = uuid(6);
    private static final UUID CI_TASK_ID = uuid(7);
    private static final String SCOPE_HASH = "a".repeat(64);
    private static final String ASSESSMENT_HASH = "b".repeat(64);
    private static final String PLAN_HASH = "c".repeat(64);
    private static final String SELECTED_TEST_SET_HASH = "d".repeat(64);
    private static final String CONFIGURATION_HASH = "e".repeat(64);
    private static final String IDEMPOTENCY_KEY = "j2-ci-step-3";

    @Test
    void exactPendingApprovalProducesDurablePauseSignal() {
        Fixture fixture = fixture(RegressionCiApprovalCoordinator.ApprovalState.PENDING);

        assertThatThrownBy(() -> fixture.adapter.authorize(fixture.command).block())
                .isInstanceOfSatisfying(WorkspaceJourneyApprovalPauseException.class, error -> {
                    assertThat(error.flowId()).isEqualTo(RegressionCiApprovalCoordinator.FLOW_ID);
                    assertThat(error.pauseId()).isEqualTo(PAUSE_ID);
                    assertThat(error.failureCode()).isEqualTo("J2_CI_APPROVAL_PENDING");
                    assertThat(error.disposition())
                            .isEqualTo(AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
                });
    }

    @Test
    void rejectedApprovalIsNotReportedAsPending() {
        Fixture fixture = fixture(RegressionCiApprovalCoordinator.ApprovalState.REJECTED);

        assertThatThrownBy(() -> fixture.adapter.authorize(fixture.command).block())
                .isInstanceOfSatisfying(WorkspaceJourneyCapabilityUnavailableException.class, error -> {
                    assertThat(error.failureCode()).isEqualTo("J2_CI_APPROVAL_REJECTED");
                    assertThat(error.disposition()).isEqualTo(
                            AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
                });
    }

    @Test
    void expiredApprovalRequiresRenewalInsteadOfAnotherPendingPause() {
        Fixture fixture = fixture(RegressionCiApprovalCoordinator.ApprovalState.EXPIRED);

        assertThatThrownBy(() -> fixture.adapter.authorize(fixture.command).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("J2_CI_APPROVAL_EXPIRED_RENEW_REQUIRED");
    }

    @Test
    void approvedStateWithoutVerifiedClaimFailsClosed() {
        Fixture fixture = fixture(RegressionCiApprovalCoordinator.ApprovalState.APPROVED);

        assertThatThrownBy(() -> fixture.adapter.authorize(fixture.command).block())
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_CI_APPROVAL_APPROVED_CLAIM_UNVERIFIABLE");
    }

    @Test
    void exactApprovedClaimIsReturned() {
        Fixture fixture = fixture(RegressionCiApprovalCoordinator.ApprovalState.APPROVED);
        ServerCiApprovalClaim claim = mock(ServerCiApprovalClaim.class);
        when(claim.target()).thenReturn(target(CONFIGURATION_HASH));
        when(fixture.coordinator.approvedClaim(PAUSE_ID)).thenReturn(Mono.just(claim));

        assertThat(fixture.adapter.authorize(fixture.command).block()).isSameAs(claim);
    }

    @Test
    void mismatchedApprovedClaimTargetFailsBeforeCiExecution() {
        Fixture fixture = fixture(RegressionCiApprovalCoordinator.ApprovalState.APPROVED);
        CiApprovalTarget wrong = target("f".repeat(64));
        ServerCiApprovalClaim claim = mock(ServerCiApprovalClaim.class);
        when(claim.target()).thenReturn(wrong);
        when(fixture.coordinator.approvedClaim(PAUSE_ID)).thenReturn(Mono.just(claim));

        assertThatThrownBy(() -> fixture.adapter.authorize(fixture.command).block())
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_CI_APPROVAL_CLAIM_TARGET_MISMATCH");
    }

    @Test
    void pauseAdapterAcceptsOnlyExactPendingTransition() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        RegressionCiApprovalPauseCoordinatorAdapter adapter =
                new RegressionCiApprovalPauseCoordinatorAdapter(coordinator);
        WorkspaceJourneyApprovalPauseCoordinator.WaitCommand command = waitCommand(
                RegressionCiApprovalCoordinator.FLOW_ID);
        when(coordinator.waitForApproval(any())).thenReturn(Mono.just(
                new RegressionCiApprovalCoordinator.WaitResult(
                        "WAITING_APPROVAL", APPROVAL_ID, "PENDING",
                        Instant.parse("2026-07-13T12:30:00Z"), "1".repeat(64))));

        adapter.waitForApproval(command).block();

        verify(coordinator).waitForApproval(new RegressionCiApprovalCoordinator.WaitCommand(
                PAUSE_ID, CI_TASK_ID, "worker-j2", 418L));
    }

    @Test
    void pauseAdapterRejectsForeignFlowBeforeDatabaseCall() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        RegressionCiApprovalPauseCoordinatorAdapter adapter =
                new RegressionCiApprovalPauseCoordinatorAdapter(coordinator);

        assertThatThrownBy(() -> adapter.waitForApproval(waitCommand("j1.requirement-publish")).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J2 approval pause received another flow");
        verifyNoInteractions(coordinator);
    }

    @Test
    void pauseAdapterFailsClosedOnContradictoryDatabaseState() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        RegressionCiApprovalPauseCoordinatorAdapter adapter =
                new RegressionCiApprovalPauseCoordinatorAdapter(coordinator);
        when(coordinator.waitForApproval(any())).thenReturn(Mono.just(
                new RegressionCiApprovalCoordinator.WaitResult(
                        "WAITING_APPROVAL", APPROVAL_ID, "APPROVED",
                        Instant.parse("2026-07-13T12:30:00Z"), "1".repeat(64))));

        assertThatThrownBy(() -> adapter.waitForApproval(waitCommand(
                RegressionCiApprovalCoordinator.FLOW_ID)).block())
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_CI_APPROVAL_WAIT_STATE_MISMATCH");
    }

    private static Fixture fixture(RegressionCiApprovalCoordinator.ApprovalState state) {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        RegressionAssessment assessment = mock(RegressionAssessment.class);
        RegressionPlan plan = mock(RegressionPlan.class);
        when(assessment.workspaceId()).thenReturn(WORKSPACE_ID);
        when(assessment.journeyId()).thenReturn(RUN_ID);
        when(assessment.assessmentHash()).thenReturn(ASSESSMENT_HASH);
        when(assessment.plan()).thenReturn(plan);
        when(plan.planHash()).thenReturn(PLAN_HASH);
        when(plan.selectedTestSetHash()).thenReturn(SELECTED_TEST_SET_HASH);
        J2RegressionCiApprovalBoundary.AuthorizationCommand command =
                new J2RegressionCiApprovalBoundary.AuthorizationCommand(
                        WORKSPACE_ID, RUN_ID, CI_STEP_ID, CI_REQUEST_ID, IDEMPOTENCY_KEY,
                        new Scope("tenant-j2", uuid(8), uuid(9)), SCOPE_HASH,
                        assessment, CONFIGURATION_HASH);
        AtomicReference<CiApprovalTarget> target = new AtomicReference<>();
        when(coordinator.register(any())).thenAnswer(invocation -> {
            RegressionCiApprovalCoordinator.RegistrationCommand registration = invocation.getArgument(0);
            target.set(registration.target());
            return Mono.just(new RegressionCiApprovalCoordinator.Registration(
                    PAUSE_ID, APPROVAL_ID, uuid(10), uuid(11), CI_STEP_ID, CI_TASK_ID,
                    registration.target().targetHash(),
                    Instant.parse("2026-07-13T12:30:00Z"), true));
        });
        when(coordinator.approvedClaim(PAUSE_ID)).thenReturn(Mono.empty());
        when(coordinator.find(PAUSE_ID)).thenAnswer(ignored -> Mono.just(view(target.get(), state)));
        return new Fixture(coordinator, new RegressionCiApprovalBoundaryAdapter(coordinator),
                command, target);
    }

    private static RegressionCiApprovalCoordinator.PauseView view(
            CiApprovalTarget target,
            RegressionCiApprovalCoordinator.ApprovalState state
    ) {
        Instant now = Instant.parse("2026-07-13T12:00:00Z");
        return new RegressionCiApprovalCoordinator.PauseView(
                PAUSE_ID, WORKSPACE_ID, RUN_ID, uuid(10), uuid(11), CI_STEP_ID, CI_TASK_ID,
                CI_REQUEST_ID, IDEMPOTENCY_KEY, RUN_ID, SCOPE_HASH, ASSESSMENT_HASH,
                PLAN_HASH, SELECTED_TEST_SET_HASH, CONFIGURATION_HASH, target.targetHash(),
                List.of("com.example.ExactTest"), "requester-j2", APPROVAL_ID,
                now, now.plusSeconds(1_800), "WAITING_APPROVAL", state,
                Optional.empty(), Optional.empty(),
                Optional.empty(), now);
    }

    private static CiApprovalTarget target(String configurationHash) {
        CiApprovalTarget draft = new CiApprovalTarget(
                SCOPE_HASH, WORKSPACE_ID, RUN_ID, CI_STEP_ID, CI_REQUEST_ID,
                IDEMPOTENCY_KEY, ASSESSMENT_HASH, PLAN_HASH, SELECTED_TEST_SET_HASH,
                configurationHash, "0".repeat(64));
        return new CiApprovalTarget(
                draft.scopeHash(), draft.workspaceId(), draft.journeyId(), draft.ciStepId(),
                draft.ciRequestId(), draft.ciIdempotencyKey(), draft.assessmentHash(),
                draft.regressionPlanHash(), draft.selectedTestSetHash(),
                draft.ciConfigurationHash(), RegressionHashing.ciApprovalTargetHash(draft));
    }

    private static WorkspaceJourneyApprovalPauseCoordinator.WaitCommand waitCommand(String flowId) {
        return new WorkspaceJourneyApprovalPauseCoordinator.WaitCommand(
                flowId, PAUSE_ID, CI_TASK_ID, "worker-j2", 418L,
                "J2_CI_APPROVAL_PENDING", AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
    }

    private static UUID uuid(long value) {
        return UUID.fromString("41800000-0000-0000-0000-" + String.format("%012d", value));
    }

    private record Fixture(
            RegressionCiApprovalCoordinator coordinator,
            RegressionCiApprovalBoundaryAdapter adapter,
            J2RegressionCiApprovalBoundary.AuthorizationCommand command,
            AtomicReference<CiApprovalTarget> target
    ) { }
}
