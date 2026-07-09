package com.svedentsov.qa.orchestration.skillcurator.api;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSkillCuratorControllerTest {

    private final AgentSkillCuratorService curatorService = mock(AgentSkillCuratorService.class);
    private final AgentOpsPermissionService permissionService = mock(AgentOpsPermissionService.class);
    private final AgentSkillCuratorController controller = new AgentSkillCuratorController(curatorService, permissionService);

    @Test
    void approveRequiresAgentOpsEditPermission() {
        UUID proposalId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.empty());
        when(curatorService.approve(proposalId, "reviewer", "ok")).thenReturn(Mono.empty());

        StepVerifier.create(controller.approve(proposalId, new AgentSkillCuratorController.ReviewRequest("reviewer", "ok")))
                .verifyComplete();

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(curatorService).approve(proposalId, "reviewer", "ok");
    }

    @Test
    void approveRequiresNonBlankReviewerReason() {
        UUID proposalId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.empty());

        StepVerifier.create(controller.approve(proposalId, new AgentSkillCuratorController.ReviewRequest("reviewer", "   ")))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException exception = (ResponseStatusException) error;
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.getReason()).isEqualTo("Reviewer reason is required");
                })
                .verify();

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(curatorService, never()).approve(eq(proposalId), anyString(), anyString());
    }

    @Test
    void approveDeniedDoesNotCallService() {
        UUID proposalId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MODEL_EDIT")).thenReturn(Mono.error(new AccessDeniedException("denied")));

        StepVerifier.create(controller.approve(proposalId, new AgentSkillCuratorController.ReviewRequest("viewer", "ok")))
                .expectError(AccessDeniedException.class)
                .verify();

        verify(curatorService, never()).approve(proposalId, "viewer", "ok");
    }
}
