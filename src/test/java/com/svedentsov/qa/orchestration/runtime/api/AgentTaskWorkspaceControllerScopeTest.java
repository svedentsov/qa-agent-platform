package com.svedentsov.qa.orchestration.runtime.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceService;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentTaskWorkspaceControllerScopeTest {

    @Test
    void createReplacesClientActorWithAuthenticatedIdentity() {
        AgentTaskWorkspaceService service = mock(AgentTaskWorkspaceService.class);
        AgentTaskWorkspaceController controller = new AgentTaskWorkspaceController(
                service,
                new ObjectMapper(),
                mock(OrchestrationResourceScopeAuthorizer.class)
        );
        AgentTaskWorkspace workspace = workspace("alice");
        when(service.create(any())).thenReturn(Mono.just(workspace));
        AgentTaskWorkspaceRequests.CreateWorkspace request = new AgentTaskWorkspaceRequests.CreateWorkspace(
                null, null, "task", ".", "HEAD", "default", "attacker", "test"
        );

        StepVerifier.create(controller.create(request).contextWrite(context -> context.put(
                        RequestIdentity.CONTEXT_KEY,
                        RequestIdentity.authenticated(
                                "alice", "user-42", List.of(), List.of("ORCHESTRATION_MANAGE"), List.of(), List.of()
                        )
                )))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<AgentTaskWorkspaceRequests.CreateWorkspace> captor =
                ArgumentCaptor.forClass(AgentTaskWorkspaceRequests.CreateWorkspace.class);
        verify(service).create(captor.capture());
        assertThat(captor.getValue().actor()).isEqualTo("user-42");
    }

    @Test
    void anotherOwnerCannotStartWorkspaceRun() {
        AgentTaskWorkspaceService service = mock(AgentTaskWorkspaceService.class);
        OrchestrationResourceScopeAuthorizer authorizer = mock(OrchestrationResourceScopeAuthorizer.class);
        AgentTaskWorkspaceController controller = new AgentTaskWorkspaceController(
                service, new ObjectMapper(), authorizer
        );
        UUID workspaceId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace("bob");
        workspace.setId(workspaceId);
        when(service.get(workspaceId)).thenReturn(Mono.just(workspace));
        when(authorizer.verifyOwner("bob"))
                .thenReturn(Mono.error(new AccessDeniedException("another owner")));

        StepVerifier.create(controller.startRun(
                                workspaceId,
                                new AgentTaskWorkspaceRequests.WorkspaceCommand("attacker", "run", null)
                        )
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                RequestIdentity.authenticated(
                                        "alice", "alice", List.of(), List.of("ORCHESTRATION_EXECUTE"), List.of(), List.of()
                                )
                        )))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(service, never()).startRun(any(), any());
    }

    private AgentTaskWorkspace workspace(String owner) {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setCreatedBy(owner);
        workspace.setTaskTitle("task");
        return workspace;
    }
}
