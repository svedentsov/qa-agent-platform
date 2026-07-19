package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantAccessGuard;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantWorkspaceScopeDirectory;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReleaseGateApprovalControllerTest {

    @Test
    void rejectsDirectLookupBeforeReadingAReviewFromPostgres() {
        UUID workspaceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        ReleaseGateApprovalCoordinator coordinator = mock(ReleaseGateApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer =
                mock(OrchestrationResourceScopeAuthorizer.class);
        QaAssistantWorkspaceScopeDirectory scopes = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard accessGuard = mock(QaAssistantAccessGuard.class);
        when(authorizer.verify("tenant-j7", projectId, sessionId))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        ReleaseGateApprovalController controller = new ReleaseGateApprovalController(
                coordinator, authorizer, scopes, accessGuard);

        assertThatThrownBy(() -> controller.find(
                requestId, workspaceId, "tenant-j7", projectId, sessionId).block())
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("denied");

        verifyNoInteractions(coordinator, scopes, accessGuard);
    }

    @Test
    void rejectsAssistantRunLookupBeforeReadingAReviewFromPostgres() {
        UUID workspaceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID assistantRunId = UUID.randomUUID();
        AssistantScope scope = new AssistantScope(
                "tenant-j7", projectId, sessionId, workspaceId);
        ReleaseGateApprovalCoordinator coordinator = mock(ReleaseGateApprovalCoordinator.class);
        OrchestrationResourceScopeAuthorizer authorizer =
                mock(OrchestrationResourceScopeAuthorizer.class);
        QaAssistantWorkspaceScopeDirectory scopes = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard accessGuard = mock(QaAssistantAccessGuard.class);
        when(scopes.resolve(workspaceId)).thenReturn(Mono.just(scope));
        when(accessGuard.verify(scope))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        ReleaseGateApprovalController controller = new ReleaseGateApprovalController(
                coordinator, authorizer, scopes, accessGuard);

        assertThatThrownBy(() -> controller.findByAssistantRun(
                workspaceId, assistantRunId).block())
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("denied");

        verifyNoInteractions(coordinator, authorizer);
    }
}
