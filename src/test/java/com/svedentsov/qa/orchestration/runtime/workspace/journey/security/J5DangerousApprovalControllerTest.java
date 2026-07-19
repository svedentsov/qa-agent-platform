package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator.DecisionCommand;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator.PauseView;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ApprovalDecision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class J5DangerousApprovalControllerTest {

    private static final UUID PAUSE_ID = uuid(1);
    private static final UUID APPROVAL_ID = uuid(2);
    private static final UUID ASSISTANT_RUN_ID = uuid(3);
    private static final UUID WORKSPACE_ID = uuid(4);
    private static final UUID PROJECT_ID = uuid(5);
    private static final UUID SESSION_ID = uuid(6);
    private static final String TENANT_ID = "tenant-j5-controller";

    @Test
    void authorizationFailureStopsAssistantRunLookupBeforeAnyApprovalRead() {
        J5DangerousApprovalCoordinator coordinator = mock(J5DangerousApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer =
            mock(OrchestrationResourceScopeAuthorizer.class);
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID))
            .thenReturn(Mono.error(new AccessDeniedException("denied")));
        J5DangerousApprovalController controller =
            new J5DangerousApprovalController(coordinator, authorizer);

        assertThatThrownBy(() -> controller.findByAssistantRun(
            ASSISTANT_RUN_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID).block())
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("denied");

        verify(authorizer).verify(TENANT_ID, PROJECT_ID, SESSION_ID);
        verifyNoInteractions(coordinator);
    }

    @Test
    void scopeMismatchStopsDirectReadAndDecision() {
        J5DangerousApprovalCoordinator coordinator = mock(J5DangerousApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer =
            mock(OrchestrationResourceScopeAuthorizer.class);
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID)).thenReturn(Mono.empty());
        when(coordinator.belongsToScope(
            PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID))
            .thenReturn(Mono.just(false));
        J5DangerousApprovalController controller =
            new J5DangerousApprovalController(coordinator, authorizer);

        assertThatThrownBy(() -> controller.approve(
            PAUSE_ID, APPROVAL_ID, decisionRequest()).block())
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("J5_DANGEROUS_APPROVAL_SCOPE_MISMATCH");

        verify(authorizer).verify(TENANT_ID, PROJECT_ID, SESSION_ID);
        verify(coordinator).belongsToScope(
            PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID);
        verify(coordinator, never()).find(any());
        verify(coordinator, never()).decide(any());
    }

    @Test
    void exactAuthorizedScopeIsReadBeforeTheApprovalDecision() {
        J5DangerousApprovalCoordinator coordinator = mock(J5DangerousApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer =
            mock(OrchestrationResourceScopeAuthorizer.class);
        PauseView pending = mock(PauseView.class);
        PauseView approved = mock(PauseView.class);
        J5DangerousApprovalController.DecisionRequest request = decisionRequest();
        DecisionCommand command = new DecisionCommand(
            PAUSE_ID, APPROVAL_ID, ApprovalDecision.APPROVED,
            request.reason(), request.idempotencyKey());
        when(authorizer.verify(TENANT_ID, PROJECT_ID, SESSION_ID)).thenReturn(Mono.empty());
        when(coordinator.belongsToScope(
            PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID))
            .thenReturn(Mono.just(true));
        when(coordinator.find(PAUSE_ID)).thenReturn(Mono.just(pending));
        when(coordinator.decide(command)).thenReturn(Mono.just(approved));
        J5DangerousApprovalController controller =
            new J5DangerousApprovalController(coordinator, authorizer);

        assertThat(controller.approve(PAUSE_ID, APPROVAL_ID, request).block())
            .isEqualTo(approved);

        InOrder order = inOrder(authorizer, coordinator);
        order.verify(authorizer).verify(TENANT_ID, PROJECT_ID, SESSION_ID);
        order.verify(coordinator).belongsToScope(
            PAUSE_ID, WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID);
        order.verify(coordinator).find(PAUSE_ID);
        order.verify(coordinator).decide(command);
    }

    private static J5DangerousApprovalController.DecisionRequest decisionRequest() {
        return new J5DangerousApprovalController.DecisionRequest(
            WORKSPACE_ID, TENANT_ID, PROJECT_ID, SESSION_ID,
            "Exact dangerous scenarios and environment reviewed",
            "j5-controller-approve-1");
    }

    private static UUID uuid(long value) {
        return UUID.fromString(
            "41950000-0000-0000-0000-" + String.format("%012d", value));
    }
}
