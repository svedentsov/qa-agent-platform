package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.CaptureStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QaAssistantChangeSetCaptureControllerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void resolvesAndAuthorizesServerScopeBeforeCreatingCapture() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        QaAssistantContracts.AssistantScope scope = new QaAssistantContracts.AssistantScope(
                "tenant-a", UUID.randomUUID(), UUID.randomUUID(), workspaceId);
        QaAssistantWorkspaceScopeDirectory directory = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard guard = mock(QaAssistantAccessGuard.class);
        WorkspaceChangeSetCaptureService service = mock(WorkspaceChangeSetCaptureService.class);
        CaptureView view = queued(workspaceId);
        when(directory.resolve(workspaceId)).thenReturn(Mono.just(scope));
        when(guard.verify(scope)).thenReturn(Mono.empty());
        when(service.create(scope, "main", "HEAD", "capture-1")).thenReturn(Mono.just(view));
        var controller = new QaAssistantChangeSetCaptureController(directory, guard, service);

        StepVerifier.create(controller.create(workspaceId, mapper.readTree("""
                        {"baseRef":"main","headRef":"HEAD","idempotencyKey":"capture-1"}
                        """)))
                .expectNext(view)
                .verifyComplete();

        var order = inOrder(directory, guard, service);
        order.verify(directory).resolve(workspaceId);
        order.verify(guard).verify(scope);
        order.verify(service).create(scope, "main", "HEAD", "capture-1");
    }

    @Test
    void accessDenialStopsCaptureLookup() {
        UUID workspaceId = UUID.randomUUID();
        UUID captureId = UUID.randomUUID();
        QaAssistantContracts.AssistantScope scope = new QaAssistantContracts.AssistantScope(
                "tenant-a", UUID.randomUUID(), UUID.randomUUID(), workspaceId);
        QaAssistantWorkspaceScopeDirectory directory = mock(QaAssistantWorkspaceScopeDirectory.class);
        QaAssistantAccessGuard guard = mock(QaAssistantAccessGuard.class);
        WorkspaceChangeSetCaptureService service = mock(WorkspaceChangeSetCaptureService.class);
        when(directory.resolve(workspaceId)).thenReturn(Mono.just(scope));
        when(guard.verify(scope)).thenReturn(Mono.error(new SecurityException("denied")));
        var controller = new QaAssistantChangeSetCaptureController(directory, guard, service);

        StepVerifier.create(controller.find(workspaceId, captureId))
                .expectError(SecurityException.class)
                .verify();
        verify(service, never()).find(scope, captureId);
    }

    private CaptureView queued(UUID workspaceId) {
        return new CaptureView(
                UUID.randomUUID(), workspaceId, CaptureStatus.QUEUED,
                "local:" + "a".repeat(64), "main", "HEAD", "qa-user",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Instant.now(), Optional.empty());
    }
}
