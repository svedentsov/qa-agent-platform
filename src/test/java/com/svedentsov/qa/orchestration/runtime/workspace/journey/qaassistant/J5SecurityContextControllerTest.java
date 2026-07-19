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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class J5SecurityContextControllerTest {

    @Test
    void checksTheExactWorkspaceScopeBeforeReadingOrParsingInput() throws Exception {
        QaAssistantContracts.AssistantScope scope = new QaAssistantContracts.AssistantScope(
                "tenant-j5", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        QaAssistantWorkspaceScopeDirectory scopes = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard guard = mock(QaAssistantAccessGuard.class);
        J5SecurityContextService service = mock(J5SecurityContextService.class);
        when(scopes.resolve(scope.workspaceId())).thenReturn(Mono.just(scope));
        when(guard.verify(scope)).thenReturn(Mono.error(
                new AccessDeniedException("J5 workspace is not allowed")));
        J5SecurityContextController controller = new J5SecurityContextController(
                scopes, guard, service);

        assertThatThrownBy(() -> controller.profiles(scope.workspaceId()).block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.sources(scope.workspaceId()).block())
                .isInstanceOf(AccessDeniedException.class);
        UUID captureId = UUID.randomUUID();
        assertThatThrownBy(() -> controller.find(scope.workspaceId(), captureId).block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.create(
                scope.workspaceId(), new ObjectMapper().readTree("{}")).block())
                .isInstanceOf(AccessDeniedException.class);

        verify(guard, org.mockito.Mockito.times(4)).verify(scope);
        verify(service, never()).profiles(any());
        verify(service, never()).sources(any());
        verify(service, never()).find(any(), any());
        verify(service, never()).create(any(), any());
    }
}
