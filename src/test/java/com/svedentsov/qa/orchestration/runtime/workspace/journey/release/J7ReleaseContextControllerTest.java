package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantAccessGuard;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantWorkspaceScopeDirectory;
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

class J7ReleaseContextControllerTest {

    @Test
    void checksWorkspaceAccessBeforeEveryReadCreateOrInputParsing() throws Exception {
        QaAssistantContracts.AssistantScope scope = new QaAssistantContracts.AssistantScope(
                "tenant-j7", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID captureId = UUID.randomUUID();
        UUID assistantRunId = UUID.randomUUID();
        QaAssistantWorkspaceScopeDirectory scopes = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard guard = mock(QaAssistantAccessGuard.class);
        J7ReleaseContextService service = mock(J7ReleaseContextService.class);
        when(scopes.resolve(scope.workspaceId())).thenReturn(Mono.just(scope));
        when(guard.verify(scope)).thenReturn(Mono.error(
                new AccessDeniedException("J7 workspace is not allowed")));
        J7ReleaseContextController controller = new J7ReleaseContextController(
                scopes, guard, service);

        assertThatThrownBy(() -> controller.eligibleRuns(scope.workspaceId())
                .collectList().block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.create(
                scope.workspaceId(), new ObjectMapper().readTree("{}"))
                .block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.find(scope.workspaceId(), captureId).block())
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.findByAssistantRun(
                scope.workspaceId(), assistantRunId).block())
                .isInstanceOf(AccessDeniedException.class);

        verify(scopes, times(4)).resolve(scope.workspaceId());
        verify(guard, times(4)).verify(scope);
        verify(service, never()).eligibleRuns(any());
        verify(service, never()).create(any(), any());
        verify(service, never()).find(any(), any());
        verify(service, never()).findByAssistantRun(any(), any());
    }
}
