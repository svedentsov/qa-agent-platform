package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class J1RequirementContextControllerTest {

    @Test
    void checksWorkspaceAccessBeforeListingCreatingFindingOrParsingInput() throws Exception {
        QaAssistantContracts.AssistantScope scope = new QaAssistantContracts.AssistantScope(
                "tenant-j1", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID captureId = UUID.randomUUID();
        QaAssistantWorkspaceScopeDirectory scopes = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard guard = mock(QaAssistantAccessGuard.class);
        J1RequirementContextService service = mock(J1RequirementContextService.class);
        when(scopes.resolve(scope.workspaceId())).thenReturn(Mono.just(scope));
        when(guard.verify(scope)).thenReturn(Mono.error(
                new AccessDeniedException("J1 workspace is not allowed")));
        J1RequirementContextController controller = new J1RequirementContextController(
                scopes, guard, service);

        assertThatThrownBy(() -> controller.approvedRequirements(scope.workspaceId())
                .collectList().block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.create(
                scope.workspaceId(), new ObjectMapper().readTree("{}"))
                .block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.find(scope.workspaceId(), captureId).block())
                .isInstanceOf(AccessDeniedException.class);

        verify(scopes, times(3)).resolve(scope.workspaceId());
        verify(guard, times(3)).verify(scope);
        verify(service, never()).approvedRequirements(any());
        verify(service, never()).create(any(), any());
        verify(service, never()).find(any(), any());
    }
}
