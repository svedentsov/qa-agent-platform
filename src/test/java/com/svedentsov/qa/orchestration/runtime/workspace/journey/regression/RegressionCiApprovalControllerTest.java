package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RegressionCiApprovalControllerTest {

    private static final UUID PAUSE_ID = uuid(1);
    private static final UUID APPROVAL_ID = uuid(2);
    private static final UUID ASSISTANT_RUN_ID = uuid(3);
    private static final UUID WORKSPACE_ID = uuid(4);
    private static final UUID PROJECT_ID = uuid(5);
    private static final UUID SESSION_ID = uuid(6);
    private static final String TENANT_ID = "tenant-j2-controller";

    @Test
    void rejectsOutOfScopePauseBeforeReadingOrDecidingIt() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID)).thenReturn(Mono.empty());
        when(coordinator.belongsToScope(
                PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID))
                .thenReturn(Mono.just(false));
        RegressionCiApprovalController controller =
                new RegressionCiApprovalController(coordinator, authorizer);
        RegressionCiApprovalController.DecisionRequest request = decisionRequest();

        assertThatThrownBy(() -> controller.approve(PAUSE_ID, APPROVAL_ID, request).block())
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("J2_CI_APPROVAL_PAUSE_SCOPE_MISMATCH");

        verify(authorizer).verify(TENANT_ID, PROJECT_ID, SESSION_ID);
        verify(coordinator).belongsToScope(
                PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID);
        verifyNoMoreApprovalCalls(coordinator);
    }

    @Test
    void authorizationFailureStopsBeforeAnyCoordinatorCall() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID))
                .thenReturn(Mono.error(new AccessDeniedException("outside scope")));
        RegressionCiApprovalController controller =
                new RegressionCiApprovalController(coordinator, authorizer);

        assertThatThrownBy(() -> controller.find(
                PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID).block())
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("outside scope");
        verifyNoInteractions(coordinator);
    }

    @Test
    void approveUsesTheCurrentApprovalOnlyAfterExactScopeCheck() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        RegressionCiApprovalCoordinator.PauseView pending = pause(
                WORKSPACE_ID, RegressionCiApprovalCoordinator.ApprovalState.PENDING,
                Optional.empty());
        RegressionCiApprovalCoordinator.PauseView approved = pause(
                WORKSPACE_ID, RegressionCiApprovalCoordinator.ApprovalState.APPROVED,
                Optional.of(uuid(20)));
        RegressionCiApprovalController.DecisionRequest request = decisionRequest();
        RegressionCiApprovalCoordinator.DecisionCommand decision =
                new RegressionCiApprovalCoordinator.DecisionCommand(
                        PAUSE_ID, APPROVAL_ID,
                        RegressionCiApprovalCoordinator.ApprovalDecision.APPROVED,
                        request.reason(), request.idempotencyKey());
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID)).thenReturn(Mono.empty());
        when(coordinator.belongsToScope(
                PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID))
                .thenReturn(Mono.just(true));
        when(coordinator.find(PAUSE_ID)).thenReturn(Mono.just(pending));
        when(coordinator.decide(decision)).thenReturn(Mono.just(approved));
        RegressionCiApprovalController controller =
                new RegressionCiApprovalController(coordinator, authorizer);

        assertThat(controller.approve(PAUSE_ID, APPROVAL_ID, request).block())
                .isEqualTo(approved);

        verify(coordinator).decide(decision);
    }

    @Test
    void assistantRunLookupRejectsAWorkspaceMismatchInReturnedView() {
        RegressionCiApprovalCoordinator coordinator = mock(RegressionCiApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID)).thenReturn(Mono.empty());
        when(coordinator.findByAssistantRun(
                ASSISTANT_RUN_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID))
                .thenReturn(Mono.just(pause(
                        uuid(99), RegressionCiApprovalCoordinator.ApprovalState.PENDING,
                        Optional.empty())));
        RegressionCiApprovalController controller =
                new RegressionCiApprovalController(coordinator, authorizer);

        assertThatThrownBy(() -> controller.findByAssistantRun(
                ASSISTANT_RUN_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID).block())
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("J2_CI_APPROVAL_PAUSE_SCOPE_MISMATCH");
    }

    private static void verifyNoMoreApprovalCalls(RegressionCiApprovalCoordinator coordinator) {
        verify(coordinator, org.mockito.Mockito.never()).find(PAUSE_ID);
        verify(coordinator, org.mockito.Mockito.never())
                .decide(org.mockito.ArgumentMatchers.any());
    }

    private static RegressionCiApprovalController.DecisionRequest decisionRequest() {
        return new RegressionCiApprovalController.DecisionRequest(
                WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID,
                "exact selected test set approved", "approve-j2-1");
    }

    private static RegressionCiApprovalCoordinator.PauseView pause(
            UUID workspaceId,
            RegressionCiApprovalCoordinator.ApprovalState state,
            Optional<UUID> resumeId
    ) {
        Instant now = Instant.parse("2026-07-13T12:00:00Z");
        return new RegressionCiApprovalCoordinator.PauseView(
                PAUSE_ID, workspaceId, uuid(7), uuid(8), uuid(9), uuid(10), uuid(11),
                uuid(12), "j2-ci-exact", uuid(7), "a".repeat(64), "b".repeat(64),
                "c".repeat(64), "d".repeat(64), "e".repeat(64), "f".repeat(64),
                List.of("com.example.ExactTest"), "requester-j2", APPROVAL_ID,
                now, now.plusSeconds(1_800), "WAITING_APPROVAL", state,
                Optional.of("approver-j2"),
                Optional.of(now.plusSeconds(5)), resumeId, now.plusSeconds(6));
    }

    private static UUID uuid(long value) {
        return UUID.fromString("41900000-0000-0000-0000-" + String.format("%012d", value));
    }
}
